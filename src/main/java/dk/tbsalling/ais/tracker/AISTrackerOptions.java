package dk.tbsalling.ais.tracker;

import dk.tbsalling.aismessages.ais.messages.AISMessage;

import java.time.Clock;
import java.time.Duration;
import java.util.function.Predicate;

import static java.util.Objects.requireNonNull;

/**
 * The configuration of an {@link AISTracker}. Start from {@link #defaults()} and change what is needed:
 * <pre>{@code
 * AISTracker tracker = new AISTracker(AISTrackerOptions.defaults()
 *     .withExpiryPolicy((track, heard, kind, now) -> heard != null && heard.isBefore(now.minus(Duration.ofMinutes(10))))
 *     .withScheduledExpiry(Duration.ofSeconds(30)));
 * }</pre>
 *
 * @param messageFilter only messages satisfying this filter update the tracker.
 * @param dynamicDataHistoryMaxAge how long earlier dynamic reports of a track are kept in
 *                                 {@link AISTrack#getDynamicDataHistory()}; zero keeps no history.
 * @param baseStationsTracked whether base station reports (Message 4) create and update tracks.
 * @param expiryPolicy decides when a track is deleted; null for the default rule, by which a track is deleted when
 *                     it has had no update of any kind for more than 30 minutes.
 * @param scheduledExpiryInterval how often the tracker itself evaluates expiry, also when no messages arrive; null
 *                                if it does not.
 * @param expiryClock the clock giving the evaluation time of scheduled expiry.
 */
public record AISTrackerOptions(
        Predicate<AISMessage> messageFilter,
        Duration dynamicDataHistoryMaxAge,
        boolean baseStationsTracked,
        TrackExpiryPolicy expiryPolicy,
        Duration scheduledExpiryInterval,
        Clock expiryClock
) {

    /** Default max duration to keep dynamic history of each track */
    public static final Duration DEFAULT_DYNAMIC_DATA_HISTORY_MAX_AGE = Duration.ofHours(6);

    public AISTrackerOptions {
        requireNonNull(messageFilter);
        requireNonNull(dynamicDataHistoryMaxAge);
        requireNonNull(expiryClock);
        if (dynamicDataHistoryMaxAge.isNegative())
            throw new IllegalArgumentException("dynamicDataHistoryMaxAge must not be negative.");
        if (scheduledExpiryInterval != null && !scheduledExpiryInterval.isPositive())
            throw new IllegalArgumentException("scheduledExpiryInterval must be positive.");
    }

    /**
     * @return the options of a tracker which processes all messages, keeps 6 hours of dynamic history, tracks base
     * stations, expires tracks by the default rule, and does not evaluate expiry on a schedule.
     */
    public static AISTrackerOptions defaults() {
        return new AISTrackerOptions(msg -> true, DEFAULT_DYNAMIC_DATA_HISTORY_MAX_AGE, true, null, null, Clock.systemUTC());
    }

    public AISTrackerOptions withMessageFilter(Predicate<AISMessage> messageFilter) {
        return new AISTrackerOptions(messageFilter, dynamicDataHistoryMaxAge, baseStationsTracked, expiryPolicy, scheduledExpiryInterval, expiryClock);
    }

    public AISTrackerOptions withDynamicDataHistoryMaxAge(Duration dynamicDataHistoryMaxAge) {
        return new AISTrackerOptions(messageFilter, dynamicDataHistoryMaxAge, baseStationsTracked, expiryPolicy, scheduledExpiryInterval, expiryClock);
    }

    public AISTrackerOptions withBaseStationsTracked(boolean baseStationsTracked) {
        return new AISTrackerOptions(messageFilter, dynamicDataHistoryMaxAge, baseStationsTracked, expiryPolicy, scheduledExpiryInterval, expiryClock);
    }

    /**
     * @param expiryPolicy the policy which replaces the default rule for when a track is deleted.
     */
    public AISTrackerOptions withExpiryPolicy(TrackExpiryPolicy expiryPolicy) {
        requireNonNull(expiryPolicy);
        return new AISTrackerOptions(messageFilter, dynamicDataHistoryMaxAge, baseStationsTracked, expiryPolicy, scheduledExpiryInterval, expiryClock);
    }

    /**
     * Have the tracker evaluate expiry by itself at the given interval, on the system clock.
     */
    public AISTrackerOptions withScheduledExpiry(Duration interval) {
        return withScheduledExpiry(interval, Clock.systemUTC());
    }

    /**
     * Have the tracker evaluate expiry by itself at the given interval.
     *
     * @param interval the time from the end of one evaluation to the start of the next; must be positive.
     * @param clock gives the evaluation time.
     */
    public AISTrackerOptions withScheduledExpiry(Duration interval, Clock clock) {
        requireNonNull(interval);
        return new AISTrackerOptions(messageFilter, dynamicDataHistoryMaxAge, baseStationsTracked, expiryPolicy, interval, clock);
    }
}
