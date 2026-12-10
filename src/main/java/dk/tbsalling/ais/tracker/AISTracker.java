/*
 * AISUtils
 * - a java-based library for processing of AIS messages received from digital
 * VHF radio traffic related to maritime navigation and safety in compliance with ITU 1371.
 *
 * (C) Copyright 2011- by S-Consult ApS, DK31327490, http://s-consult.dk, Denmark.
 *
 * Released under the Creative Commons Attribution-NonCommercial-ShareAlike 3.0 Unported License.
 * For details of this license see the nearby LICENCE-full file, visit http://creativecommons.org/licenses/by-nc-sa/3.0/
 * or send a letter to Creative Commons, 171 Second Street, Suite 300, San Francisco, California, 94105, USA.
 *
 * NOT FOR COMMERCIAL USE!
 * Contact sales@s-consult.dk to obtain a commercially licensed version of this software.
 *
 */

package dk.tbsalling.ais.tracker;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Maps;
import com.google.common.eventbus.AsyncEventBus;
import com.google.common.eventbus.EventBus;
import dk.tbsalling.ais.tracker.events.*;
import dk.tbsalling.aismessages.AISInputStreamReader;
import dk.tbsalling.aismessages.ais.messages.*;

import javax.annotation.concurrent.GuardedBy;
import javax.annotation.concurrent.ThreadSafe;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import static java.time.Instant.EPOCH;
import static java.time.Instant.now;
import static java.util.Objects.requireNonNull;

/**
 * An AisTracker receives AISMessages and based on these it maintains a collection of all known tracks,
 * including their position, speed, course, etc.
 *
 * If a certain track has not received any updates for a while it enters status 'stale' and will receive
 * no further updates. Instead a new track is created if more AISMessages are received from the same vessel
 * later on.
 * <p>
 * <b>Expiry.</b> By default a track is deleted when it has had no update of any kind for more than 30 minutes. A
 * {@link TrackExpiryPolicy} given in the {@link AISTrackerOptions} replaces this rule, and can decide per track from
 * the time its position was last heard.
 * <p>
 * Expiry is evaluated
 * <ul>
 *     <li>as messages arrive, about once a minute on the tracker's wallclock, which is the timestamp of the latest
 *     message. If no messages arrive, nothing expires this way;</li>
 *     <li>whenever the application calls {@link #expireTracks(Instant)};</li>
 *     <li>at a fixed interval, if asked for with {@link AISTrackerOptions#withScheduledExpiry(Duration)}.</li>
 * </ul>
 * The last two also work on a silent feed. They take their evaluation time from the caller or from a clock, and do
 * not move the wallclock, so they never cause a later message to be refused as too old.
 * <p>
 * A track is only deleted if it is still the one that was judged: a track updated or replaced in the meantime is
 * kept, and judged again at the next evaluation. Each deletion is published as one {@link AisTrackDeletedEvent}.
 */
@ThreadSafe
public class AISTracker implements TrackEventEmitter {

    private static final Logger LOG = Logger.getLogger(AISTracker.class.getName());

    private final Predicate<AISMessage> messageFilter;

    private final AISTrackerOptions options;

    /**
     * Construct an AISTracker which processes all received AISMessages.
     */
    public AISTracker() {
        this(msg -> true);
    }

    /*
     * Construct on AISTracker which processes only messages satisfying the messageFilter.
     */
    public AISTracker(Predicate<AISMessage> messageFilter) {
        this(messageFilter, AISTrackerOptions.DEFAULT_DYNAMIC_DATA_HISTORY_MAX_AGE);
    }

    /**
     * Construct an AISTracker which processes only messages satisfying the messageFilter, and which keeps
     * the dynamic history of each track for the given duration.
     *
     * @param messageFilter only messages satisfying this filter update the tracker.
     * @param dynamicDataHistoryMaxAge how long earlier dynamic reports of a track are kept in
     *                                 {@link AISTrack#getDynamicDataHistory()}; zero keeps no history.
     */
    public AISTracker(Predicate<AISMessage> messageFilter, Duration dynamicDataHistoryMaxAge) {
        this(AISTrackerOptions.defaults().withMessageFilter(messageFilter).withDynamicDataHistoryMaxAge(dynamicDataHistoryMaxAge));
    }

    /**
     * Construct an AISTracker with the given options.
     *
     * @param options the configuration of the tracker; see {@link AISTrackerOptions#defaults()}.
     */
    public AISTracker(AISTrackerOptions options) {
        this(options, null);
    }

    /** To inject a special scheduler for unit testing */
    AISTracker(AISTrackerOptions options, ScheduledExecutorService expiryScheduler) {
        requireNonNull(options);
        this.options = options;
        this.messageFilter = options.messageFilter();
        this.dynamicDataHistoryMaxAge = options.dynamicDataHistoryMaxAge();
        shutdown = false;
        this.expiryScheduler = startScheduledExpiry(expiryScheduler);
    }

    /*
     * Update the tracker from an input stream of NMEA armoured AIS messages.
     *
     * If an IOException is thrown, the state of the tracker is maintained, and tracking
     * is resumed when this method is called again with a new InputStream.
     */
    public void update(InputStream nmeaInputStream) throws IOException {
        new AISInputStreamReader(nmeaInputStream, aisMessage -> update(aisMessage)).run();
    }

    /**
     * Update the tracker with a new AIS message.
     *
     * If there is a reception timestamp in the meta data of the AIS message, then it will be used as the
     * message timestamp. If not, current system time will be used as the timestamp.
     *
     * @param aisMessage the AIS message.
     */
    public void update(AISMessage aisMessage) {
        if (threadSafeGet(() -> shutdown))
            throw new IllegalStateException("Tracker has been requested to shutdown.");

        requireNonNull(aisMessage);

        Instant received = receivedTime(aisMessage);
        Instant timeTrackerUpdated = received == null ? now(Clock.systemUTC()) : received;

        if (messageFilter.test(aisMessage))
            updateAisTrack(aisMessage, timeTrackerUpdated);
    }

    /**
     * Update the tracker with a new AIS message.
     * <p>
     * The tracker update time orders the updates of the tracker, and must not be earlier than that of the previous
     * message. The time when a position was heard, which {@link AISTrack#getTimeOfLastUsablePosition()} gives and
     * a {@link TrackExpiryPolicy} is judged by, is kept apart from it: it is the reception timestamp in the meta data
     * of the AIS message if there is one, and the tracker update time only if there is not.
     *
     * @param aisMessage the AIS message.
     * @param timeTrackerUpdated the timestamp used to order tracker updates.
     */
    public void update(AISMessage aisMessage, Instant timeTrackerUpdated) {
        if (threadSafeGet(() -> shutdown))
            throw new IllegalStateException("Tracker has been requested to shutdown.");

        requireNonNull(aisMessage);
        requireNonNull(timeTrackerUpdated);

        if (messageFilter.test(aisMessage))
            updateAisTrack(aisMessage, timeTrackerUpdated);
    }

    /**
     * Update the tracker with separate ordering and reception times. {@code timeHeardByReceiver} is used for
     * position expiry even when the message metadata contains a different reception time. Static reports and
     * reports without a usable position do not change the last usable position's heard time.
     *
     * @param aisMessage the AIS message.
     * @param timeTrackerUpdated the timestamp used to order tracker updates; it must not precede the tracker wallclock.
     * @param timeHeardByReceiver when the receiver heard this report.
     * @throws NullPointerException if any argument is null.
     * @throws IllegalArgumentException if the ordering time is earlier than the tracker wallclock.
     * @throws IllegalStateException if the tracker has been shut down.
     */
    public void update(AISMessage aisMessage, Instant timeTrackerUpdated, Instant timeHeardByReceiver) {
        if (threadSafeGet(() -> shutdown))
            throw new IllegalStateException("Tracker has been requested to shutdown.");

        requireNonNull(aisMessage);
        requireNonNull(timeTrackerUpdated);
        requireNonNull(timeHeardByReceiver);

        if (messageFilter.test(aisMessage))
            updateAisTrack(aisMessage, timeTrackerUpdated, timeHeardByReceiver);
    }

    /**
     * Evaluate expiry of all tracks at the given time, and delete those which have expired. Call this as time
     * passes, for tracks to expire also when no messages arrive.
     * <p>
     * The evaluation time is only used to judge the tracks. It does not move the tracker's wallclock, and has no
     * influence on which messages are accepted later.
     * <p>
     * This method can be called from any thread, also while the tracker is being updated or another evaluation is
     * running. The expiry policy is called without the tracker being locked. A track which is updated, or deleted and
     * created anew, while it is being judged is not deleted. If the policy throws for a track, the failure is logged,
     * that track is kept, and the other tracks are still judged.
     *
     * @param evaluationTime the time at which expiry is evaluated.
     * @return the number of tracks deleted. An {@link AisTrackDeletedEvent} is published for each.
     * @throws IllegalStateException if the tracker has been shut down.
     */
    public int expireTracks(Instant evaluationTime) {
        requireNonNull(evaluationTime);
        if (threadSafeGet(() -> shutdown))
            throw new IllegalStateException("Tracker has been requested to shutdown.");

        return deleteExpiredTracks(evaluationTime, false);
    }

    /**
     * Check if a given vessel is currently tracked by the tracker.
     * @param mmsi The MMSI no.
     * @return true if the vessel is currently tracked, false if not.
     */
    public boolean isTracked(long mmsi) {
        return threadSafeGet(() -> tracks.containsKey(mmsi));
    }

    /**
     * Count the no. of tracks currently being tracked.
     * @return the no of tracks.
     */
    public int getNumberOfAisTracks() {
        return threadSafeGet(() -> tracks.size());
    }

    /**
     * Lookup a tracked AisTrack with the given mmsi no.
     * @param mmsi the mmsi no. to lookup.
     * @return The tracked AisTrack or null if no such track is currently tracked.
     */
    public AISTrack getAisTrack(long mmsi) {
        return threadSafeGet(() -> tracks.get(mmsi));
    }

    /**
     * Extract an immutable copy of all tracks currently tracked.
     * @return An immutable set of all tracks currently tracked.
     */
    public Set<AISTrack> getAisTracks() {
        return threadSafeGet(() -> ImmutableSet.copyOf(tracks.values()));
    }

    /* Return the value of the current wallclock. */
    public Instant getWallclock() {
        return threadSafeGet(() -> wallclock);
    }

    /* Return the instant when track history pruning was last performed. */
    public Instant getTimeOfLastPruning() {
        return threadSafeGet(() -> timeOfLastPruning);
    }

    public boolean isShutdown() {
        return threadSafeGet(() -> shutdown);
    }

    /** Shut down the tracker. Scheduled expiry, if any, stops. */
    public void shutdown() {
        lock.lock();
        try {
            shutdown = true;
        } finally {
            lock.unlock();
        }
        if (expiryScheduler != null) {
            try {
                expiryScheduler.shutdown();
                boolean cleanShutdown = expiryScheduler.awaitTermination(1, TimeUnit.MINUTES);
            } catch (InterruptedException e) {
            }
        }
        try {
            taskExecutor.shutdown();
            boolean cleanShutdown = taskExecutor.awaitTermination(1, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
        }
        lock.lock();
        try {
            // An expiry check which is still running cannot publish its deletions from here on
            eventsClosed = true;
        } finally {
            lock.unlock();
        }
        try {
            eventBusExecutor.shutdown();
            boolean cleanShutdown = eventBusExecutor.awaitTermination(1, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
        }
    }

    private <T> T threadSafeGet(Supplier<T> getter) {
        lock.lock();
        try {
            return getter.get();
        } finally {
            lock.unlock();
        }
    }

    /** The reception timestamp in the meta data of the message, or null if there is none. */
    private static Instant receivedTime(AISMessage aisMessage) {
        Metadata metadata = aisMessage.getMetadata();
        return metadata == null ? null : metadata.received();
    }

    private void updateAisTrack(final AISMessage aisMessage, final Instant timeTrackerUpdated) {
        final Instant received = receivedTime(aisMessage);
        final Instant timeHeardByReceiver = received == null ? timeTrackerUpdated : received;
        updateAisTrack(aisMessage, timeTrackerUpdated, timeHeardByReceiver);
    }

    private void updateAisTrack(final AISMessage aisMessage, final Instant timeTrackerUpdated, final Instant timeHeardByReceiver) {
        final long mmsi = aisMessage.getSourceMmsi().getMmsi();

        boolean historyPruneNeeded;
        Instant staleCheckTime = null;

        lock.lock();
        try {
            if (timeTrackerUpdated.isBefore(wallclock))
                throw new IllegalArgumentException("Current time is " + wallclock + "; message timestamp is too old: " + timeTrackerUpdated);

            setWallclock(timeTrackerUpdated);
            updateAisTrack(mmsi, aisMessage, timeTrackerUpdated, timeHeardByReceiver);

            historyPruneNeeded = isHistoryPruneNeeded();
            if (isStaleCheckNeeded()) {
                timeOfLastStaleCheck = wallclock;
                staleCheckTime = wallclock;
            }
        } finally {
            lock.unlock();
        }

        // Jobs are handed over with the lock released, so that an executor running them in the calling thread
        // does not run them, and the expiry policy, inside the lock.
        if (historyPruneNeeded)
            executeTask(this::processTrackHistory);
        if (staleCheckTime != null) {
            final Instant evaluationTime = staleCheckTime;
            executeTask(() -> deleteExpiredTracks(evaluationTime, true));
        }
    }

    private void executeTask(Runnable task) {
        try {
            taskExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            // The tracker was shut down in the meantime; there is nothing left to maintain.
        }
    }

    private void updateAisTrack(final long mmsi, final AISMessage aisMessage, final Instant timeTrackerUpdated, final Instant timeHeardByReceiver) {
        /* Assumes lock is locked */
        final AISTrack oldTrack = tracks.get(mmsi);
        if (oldTrack != null && timeTrackerUpdated.isBefore(oldTrack.getTimeOfLastUpdate()))
            throw new IllegalArgumentException("Cannot update track with an older message: " + timeTrackerUpdated + " is before previous update " + oldTrack.getTimeOfLastUpdate());

        AISTrack newTrack = null;
        boolean positionReport = true;

        if (aisMessage instanceof StaticDataReport staticDataReport) {
            newTrack = oldTrack == null ? new AISTrack(staticDataReport, timeTrackerUpdated) : new AISTrack(oldTrack, staticDataReport, timeTrackerUpdated);
            positionReport = false;
        } else if (aisMessage instanceof DynamicDataReport dynamicDataReport) {
            newTrack = oldTrack == null ? new AISTrack(dynamicDataReport, timeTrackerUpdated, timeHeardByReceiver) : oldTrack.updatedWith(dynamicDataReport, timeTrackerUpdated, timeHeardByReceiver);
            if (oldTrack != null && dynamicDataHistoryMaxAge.isZero())
                newTrack = new AISTrack(newTrack, instant -> true);
        } else if (aisMessage instanceof AidToNavigationReport aidToNavigationReport) {
            newTrack = oldTrack == null ? new AISTrack(aidToNavigationReport, timeTrackerUpdated, timeHeardByReceiver) : oldTrack.updatedWith(aidToNavigationReport, timeTrackerUpdated, timeHeardByReceiver);
        } else if (aisMessage instanceof BaseStationReport baseStationReport && options.baseStationsTracked()) {
            newTrack = oldTrack == null ? new AISTrack(baseStationReport, timeTrackerUpdated, timeHeardByReceiver) : oldTrack.updatedWith(baseStationReport, timeTrackerUpdated, timeHeardByReceiver);
        }

        if (newTrack != null) {
            tracks.put(mmsi, newTrack);
            if (oldTrack == null) {
                fireTrackCreated(newTrack);
            } else {
                fireTrackUpdated(newTrack);
                if (positionReport)
                    fireTrackDynamicsUpdated(newTrack);
            }
        }
    }

    //
    // Core data fields of the tracker
    //

    private ReentrantLock lock = new ReentrantLock();

    /** */
    @GuardedBy("lock")
    private boolean shutdown = false;

    /** Set when the event bus is about to stop accepting events */
    @GuardedBy("lock")
    private boolean eventsClosed = false;

    @GuardedBy("lock")
    private Map<Long, AISTrack> tracks = new HashMap<>();

    /** To inject special executors for unit testing */
    void setTaskExecutor(ExecutorService taskExecutor) {
        this.taskExecutor = taskExecutor;
    }

    /** Asynchroneous executor service to take care of pruning */
    private ExecutorService taskExecutor = Executors.newSingleThreadExecutor();

    //
    // Fields and methods related to the wallclock
    //

    /** Time of last update - perceived by the tracker as current time; or time as seen on the wallclock. */
    @GuardedBy("lock")
    private Instant wallclock = EPOCH;

    private void setWallclock(Instant wallclock) {
        lock.lock();
        try {
            this.wallclock = wallclock;
            fireWallclockChanged(this.wallclock);
        } finally {
            lock.unlock();
        }
    }

    //
    // Fields and methods related to pruning
    //

    /** Run through all tracks and prune historic items which have expired */
    private void processTrackHistory() {
        lock.lock();
        try {
            Map<Long, AISTrack> prunedTracks = Maps.newTreeMap();
            tracks.forEach((mmsi, track) -> {
                if (trackNeedsPruning(track)) {
                    prunedTracks.put(track.getMmsi(), new AISTrack(track, this::instantImpliesPruning));
                }
            });
            prunedTracks.forEach((mmsi, track) -> tracks.put(mmsi, prunedTracks.get(mmsi)));
            timeOfLastPruning = wallclock;
        } finally {
            lock.unlock();
        }
    }

    private boolean isHistoryPruneNeeded() {
        /* Assumes lock is locked */
        return timeOfLastPruning.isBefore(wallclock.minus(PRUNE_CHECK_PERIOD));
    }

    /** Time on the wall clock between track history pruning jobs */
    private final static Duration PRUNE_CHECK_PERIOD = Duration.ofMinutes(5);

    /** The instant in time when the last pruning job ran */
    @GuardedBy("lock")
    private Instant timeOfLastPruning = EPOCH;

    /** Max duration to keep dynamic history of each track */
    private final Duration dynamicDataHistoryMaxAge;

    /** Is this instant so old, that a history entry from it is to be pruned? */
    private boolean instantImpliesPruning(Instant instant) {
        return instant.isBefore(wallclock.minus(dynamicDataHistoryMaxAge));
    }

    /** Does this track have dynamic history which needs pruning? */
    private boolean trackNeedsPruning(AISTrack aisTrack) {
        return !aisTrack.getDynamicDataHistory().isEmpty() && instantImpliesPruning(aisTrack.getDynamicDataHistory().firstKey());
    }

    //
    // Fields and methods related to track expiry
    //

    /**
     * Judge all tracks at the given time and delete the expired ones.
     *
     * The tracks are judged without the lock held, as the policy is foreign code. A track is then only deleted if it
     * is still the very track which was judged; one that was updated, pruned or created anew in the meantime stays.
     *
     * @param requestedByUpdate true for the check which an update of the tracker asked for; it is carried out even
     *                          if the tracker is shut down before it gets to run.
     * @return the number of tracks deleted.
     */
    private int deleteExpiredTracks(Instant evaluationTime, boolean requestedByUpdate) {
        List<AISTrack> candidates;
        TrackExpiryPolicy policy;

        lock.lock();
        try {
            candidates = tracks.values().stream().sorted(Comparator.comparingLong(AISTrack::getMmsi)).toList();
            policy = expiryPolicy();
        } finally {
            lock.unlock();
        }

        List<AISTrack> expiredTracks = candidates.stream().filter(track -> isExpired(policy, track, evaluationTime)).toList();
        int numberOfDeletedTracks = 0;

        lock.lock();
        try {
            // A deletion must be published, which is no longer possible once the event bus is closed
            if (!eventsClosed && (!shutdown || requestedByUpdate)) {
                for (AISTrack track : expiredTracks) {
                    if (tracks.get(track.getMmsi()) == track) {
                        tracks.remove(track.getMmsi());
                        fireTrackDeleted(track);
                        numberOfDeletedTracks++;
                    }
                }
            }
        } finally {
            lock.unlock();
        }

        return numberOfDeletedTracks;
    }

    /** The configured policy; or else the rule that a track is stale when it has had no update for the stale period. */
    private TrackExpiryPolicy expiryPolicy() {
        /* Assumes lock is locked */
        final Duration stalePeriod = STALE_PERIOD;
        return options.expiryPolicy() != null ? options.expiryPolicy() :
                (track, timeOfLastUsablePosition, kindOfLastUsablePosition, evaluationTime) -> track.getTimeOfLastUpdate().isBefore(evaluationTime.minus(stalePeriod));
    }

    /** A policy which fails for a track does not expire it, and does not keep other tracks from being judged. */
    private boolean isExpired(TrackExpiryPolicy policy, AISTrack track, Instant evaluationTime) {
        boolean expired = false;
        try {
            expired = policy.isExpired(track, track.getTimeOfLastUsablePosition(), track.getKindOfLastUsablePosition(), evaluationTime);
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Expiry policy failed for track with MMSI " + track.getMmsi() + " evaluated at " + evaluationTime + "; the track is kept.", e);
        }
        return expired;
    }

    private ScheduledExecutorService startScheduledExpiry(ScheduledExecutorService scheduler) {
        ScheduledExecutorService startedScheduler = null;
        Duration interval = options.scheduledExpiryInterval();
        if (interval != null) {
            startedScheduler = scheduler != null ? scheduler : Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "AISTracker-expiry");
                thread.setDaemon(true);
                return thread;
            });
            // One evaluation at a time: the next one is not started before the previous has ended
            long nanos = TimeUnit.NANOSECONDS.convert(interval);
            startedScheduler.scheduleWithFixedDelay(this::runScheduledExpiry, nanos, nanos, TimeUnit.NANOSECONDS);
        }
        return startedScheduler;
    }

    private void runScheduledExpiry() {
        try {
            deleteExpiredTracks(options.expiryClock().instant(), false);
        } catch (RuntimeException e) {
            // An exception escaping here would end the schedule
            LOG.log(Level.WARNING, "Scheduled track expiry failed.", e);
        }
    }

    /** Evaluates expiry at a fixed interval; null if this is not asked for. */
    private final ScheduledExecutorService expiryScheduler;

    private boolean isStaleCheckNeeded() {
        lock.lock();
        try {
            return timeOfLastStaleCheck.isBefore(wallclock.minus(STALE_CHECK_PERIOD));
        } finally {
            lock.unlock();
        }
    }

    void setStaleCheckPeriod(Duration staleCheckPeriod) {
        lock.lock();
        try {
            STALE_CHECK_PERIOD = staleCheckPeriod;
        } finally {
            lock.unlock();
        }
    }

    void setStalePeriod(Duration stalePeriod) {
        lock.lock();
        try {
            STALE_PERIOD = stalePeriod;
        } finally {
            lock.unlock();
        }
    }

    /** Every this duration on the wallclock tracks are checked to be stale */
    private Duration STALE_CHECK_PERIOD = Duration.ofMinutes(1);

    /** Tracks not updated within this duration are considered stale. */
    private Duration STALE_PERIOD = Duration.ofMinutes(30);

    /**
     * The wallclock when a stale check was last asked for by an update. It is on the wallclock like the timestamps
     * of the messages, and is left alone by expiry evaluated at any other time.
     */
    @GuardedBy("lock")
    private Instant timeOfLastStaleCheck = EPOCH;

    //
    // Fields and methods related to event firing
    // The event bus is Guava Eventbus - see more: http://docs.guava-libraries.googlecode.com/git/javadoc/com/google/common/eventbus/EventBus.html
    //

    private final ExecutorService eventBusExecutor = Executors.newCachedThreadPool();
    private final EventBus eventBus = new AsyncEventBus(eventBusExecutor);

    @Override
    public void registerSubscriber(Object subscriber) {
        eventBus.register(subscriber);
    }

    private void fireTrackCreated(AISTrack track) {
        eventBus.post(new AisTrackCreatedEvent(track));
    }

    private void fireTrackUpdated(AISTrack track) {
        eventBus.post(new AisTrackUpdatedEvent(track));
    }

    private void fireTrackDynamicsUpdated(AISTrack track) {
        eventBus.post(new AisTrackDynamicsUpdatedEvent(track));
    }

    private void fireTrackDeleted(AISTrack track) {
        eventBus.post(new AisTrackDeletedEvent(track));
    }

    private void fireWallclockChanged(Instant wallclock) {
        eventBus.post(new WallclockChangedEvent(getWallclock()));
    }
}
