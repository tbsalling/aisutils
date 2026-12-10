package dk.tbsalling.ais.tracker;

import dk.tbsalling.ais.tracker.TrackerTestSupport.Events;
import dk.tbsalling.ais.tracker.TrackerTestSupport.MutableClock;
import dk.tbsalling.aismessages.AISMessageDecoder;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static dk.tbsalling.ais.tracker.TrackerTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AISTrackerExpiryTest {

    private static final long MMSI = mmsiOf(POSITION_1);
    private static final Duration TEN_MINUTES = Duration.ofMinutes(10);

    /** Expires a track when its position was heard more than 10 minutes ago; tracks without a position stay. */
    private static final TrackExpiryPolicy POSITION_OLDER_THAN_TEN_MINUTES =
            (track, heard, kind, now) -> heard != null && heard.isBefore(now.minus(TEN_MINUTES));

    private static AISTracker trackerWith(TrackExpiryPolicy policy) {
        AISTracker tracker = new AISTracker(AISTrackerOptions.defaults().withExpiryPolicy(policy));
        tracker.setTaskExecutor(new CurrentThreadExecutor());
        return tracker;
    }

    //
    // The default rule of existing consumers
    //

    @Test
    void defaultRuleKeepsTrackUpdatedExactlyThirtyMinutesAgoAndDeletesAnOlderOne() {
        // Arrange
        AISTracker sut = new AISTracker();
        sut.update(message(POSITION_1), T);

        // Act
        int deletedAtBoundary = sut.expireTracks(T.plus(Duration.ofMinutes(30)));
        boolean trackedAtBoundary = sut.isTracked(MMSI);
        int deletedPastBoundary = sut.expireTracks(T.plus(Duration.ofMinutes(30)).plusMillis(1));
        sut.shutdown();

        // Assert
        assertEquals(0, deletedAtBoundary);
        assertTrue(trackedAtBoundary);
        assertEquals(1, deletedPastBoundary);
        assertFalse(sut.isTracked(MMSI));
    }

    @Test
    void defaultRuleIsRefreshedByStaticUpdate() {
        // Arrange
        AISTracker sut = new AISTracker(msg -> true, Duration.ofHours(1));
        sut.update(message(POSITION_1), T);
        sut.update(message(STATIC), T.plus(Duration.ofMinutes(20)));

        // Act
        int deleted = sut.expireTracks(T.plus(Duration.ofMinutes(40)));
        sut.shutdown();

        // Assert
        assertEquals(0, deleted);
        assertTrue(sut.isTracked(MMSI));
    }

    @Test
    void defaultRuleStillExpiresTracksAsMessagesArrive() {
        // Arrange
        AISTracker sut = new AISTracker();
        sut.setTaskExecutor(new CurrentThreadExecutor());
        sut.update(message(POSITION_1), T);

        // Act
        sut.update(message(OTHER_POSITION), T.plus(Duration.ofMinutes(31)));
        sut.shutdown();

        // Assert
        assertFalse(sut.isTracked(MMSI));
        assertTrue(sut.isTracked(OTHER_MMSI));
    }

    //
    // Time of position heard, apart from the timestamp ordering updates
    //

    @Test
    void positionHeardTimeComesFromMessageMetadataAndUpdateTimeFromTimestamp() {
        // Arrange
        AISTracker sut = new AISTracker();
        Instant heard = T.minus(Duration.ofHours(2));

        // Act
        sut.update(message(heard, POSITION_1), T);
        AISTrack track = sut.getAisTrack(MMSI);
        sut.shutdown();

        // Assert
        assertEquals(heard, track.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.DYNAMIC, track.getKindOfLastUsablePosition());
        assertEquals(T, track.getTimeOfDynamicUpdate());
        assertEquals(T, track.getTimeOfLastUpdate());
        assertEquals(T, sut.getWallclock());
    }

    @Test
    void explicitHeardTimeOverridesMetadataForPositionExpiry() {
        // Arrange
        AISTracker sut = trackerWith(POSITION_OLDER_THAN_TEN_MINUTES);
        Instant firstHeard = T.minusSeconds(5);
        Instant secondHeard = T.minusSeconds(3);

        // Act
        sut.update(message(T.plusSeconds(50), POSITION_1), T, firstHeard);
        AISTrack first = sut.getAisTrack(MMSI);
        sut.update(message(T.plusSeconds(60), POSITION_2), T.plusSeconds(1), secondHeard);
        AISTrack second = sut.getAisTrack(MMSI);
        int atBoundary = sut.expireTracks(secondHeard.plus(TEN_MINUTES));
        int pastBoundary = sut.expireTracks(secondHeard.plus(TEN_MINUTES).plusMillis(1));
        sut.shutdown();

        // Assert
        assertEquals(firstHeard, first.getTimeOfLastUsablePosition());
        assertEquals(secondHeard, second.getTimeOfLastUsablePosition());
        assertEquals(T.plusSeconds(1), second.getTimeOfDynamicUpdate());
        assertEquals(T.plusSeconds(1), sut.getWallclock());
        assertEquals(0, atBoundary);
        assertEquals(1, pastBoundary);
    }

    @Test
    void explicitHeardTimeWorksForStationAndAidToNavigationReports() {
        // Arrange
        AISTracker sut = trackerWith((track, heard, kind, now) -> false);
        String aidReport = "!AIVDM,1,1,,A,E0000ChcFstP000000000000000?iM91:RGuH00003RP10,4*3F";
        long aidMmsi = mmsiOf(aidReport);
        Instant heard = T.minusSeconds(10);

        // Act
        sut.update(message(T.plusSeconds(50), BASE_STATION_1), T, heard);
        sut.update(message(T.plusSeconds(50), aidReport), T, heard);
        sut.update(message(T.plusSeconds(60), BASE_STATION_2), T.plusSeconds(1), heard.plusSeconds(2));
        sut.update(message(T.plusSeconds(60), aidReport), T.plusSeconds(1), heard.plusSeconds(2));
        AISTrack station = sut.getAisTrack(BASE_STATION_MMSI);
        AISTrack aid = sut.getAisTrack(aidMmsi);
        sut.shutdown();

        // Assert
        assertEquals(heard.plusSeconds(2), station.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.BASE_STATION, station.getKindOfLastUsablePosition());
        assertEquals(T.plusSeconds(1), station.getTimeOfBaseStationUpdate());
        assertEquals(heard.plusSeconds(2), aid.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.AID_TO_NAVIGATION, aid.getKindOfLastUsablePosition());
        assertEquals(T.plusSeconds(1), aid.getTimeOfAtonUpdate());
    }

    @Test
    void explicitHeardTimeDoesNotRefreshStaticOrUnavailablePositions() {
        // Arrange
        AISTracker sut = trackerWith((track, heard, kind, now) -> false);
        Instant heard = T.minusSeconds(10);
        sut.update(message(OTHER_POSITION), T, heard);
        sut.update(message(POSITION_1), T, heard);

        // Act
        sut.update(message(OTHER_POSITION_MISSING), T.plusSeconds(1), T.plusSeconds(50));
        sut.update(message(STATIC), T.plusSeconds(2), T.plusSeconds(60));
        AISTrack missing = sut.getAisTrack(OTHER_MMSI);
        AISTrack staticUpdated = sut.getAisTrack(MMSI);
        sut.shutdown();

        // Assert
        assertEquals(heard, missing.getTimeOfLastUsablePosition());
        assertEquals(heard, staticUpdated.getTimeOfLastUsablePosition());
        assertEquals(T.plusSeconds(1), missing.getTimeOfLastUpdate());
        assertEquals(T.plusSeconds(2), staticUpdated.getTimeOfLastUpdate());
    }

    @Test
    void explicitHeardTimeStillEnforcesOrderingAndRejectsNullArguments() {
        // Arrange
        AISTracker sut = new AISTracker();
        AISMessage report = message(POSITION_1);
        sut.update(report, T, T.plusSeconds(20));

        // Act and Assert
        assertThrows(IllegalArgumentException.class, () -> sut.update(report, T.minusSeconds(1), T.plusSeconds(30)));
        assertThrows(NullPointerException.class, () -> sut.update(null, T, T));
        assertThrows(NullPointerException.class, () -> sut.update(report, null, T));
        assertThrows(NullPointerException.class, () -> sut.update(report, T, null));
        assertEquals(T, sut.getWallclock());
        assertEquals(T.plusSeconds(20), sut.getAisTrack(MMSI).getTimeOfLastUsablePosition());
        sut.shutdown();
        assertThrows(IllegalStateException.class, () -> sut.update(report, T, T));
    }

    @Test
    void explicitHeardTimeRespectsMessageFilter() {
        // Arrange
        AISTracker sut = new AISTracker(message -> false);

        // Act
        sut.update(message(POSITION_1), T, T.minusSeconds(1));
        sut.shutdown();

        // Assert
        assertFalse(sut.isTracked(MMSI));
        assertEquals(Instant.EPOCH, sut.getWallclock());
    }

    @Test
    void positionHeardTimeFallsBackToTimestampWhenMetadataHasNoReceptionTime() {
        // Arrange
        AISTracker sut = new AISTracker();

        // Act
        sut.update(message(POSITION_1), T);
        AISTrack track = sut.getAisTrack(MMSI);
        sut.shutdown();

        // Assert
        assertEquals(T, track.getTimeOfLastUsablePosition());
    }

    @Test
    void positionHeardTimeFollowsLatestAcceptedReportEvenWhenHeardEarlier() {
        // Arrange
        AISTracker sut = new AISTracker();
        sut.update(message(T.plusSeconds(50), POSITION_1), T);

        // Act
        sut.update(message(T.plusSeconds(20), POSITION_2), T.plusSeconds(1));
        AISTrack track = sut.getAisTrack(MMSI);
        sut.shutdown();

        // Assert
        assertEquals(T.plusSeconds(20), track.getTimeOfLastUsablePosition());
        assertEquals(T.plusSeconds(1), track.getTimeOfDynamicUpdate());
    }

    @Test
    void reportWithoutPositionKeepsPreviousPositionHeardTimeAndKind() {
        // Arrange
        AISTracker sut = new AISTracker();
        sut.update(message(T, OTHER_POSITION), T);

        // Act
        sut.update(message(T.plusSeconds(60), OTHER_POSITION_MISSING), T.plusSeconds(60));
        AISTrack track = sut.getAisTrack(OTHER_MMSI);
        sut.shutdown();

        // Assert
        assertNull(track.getLatitude());
        assertNull(track.getLongitude());
        assertEquals(T.plusSeconds(60), track.getTimeOfDynamicUpdate());
        assertEquals(T, track.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.DYNAMIC, track.getKindOfLastUsablePosition());
    }

    @Test
    void positionAtZeroZeroIsUsableAndOneNeverAvailableIsNot() {
        // Arrange
        AISTracker zero = new AISTracker();
        AISTracker missing = new AISTracker();

        // Act
        zero.update(message(OTHER_POSITION_ZERO), T);
        missing.update(message(OTHER_POSITION_MISSING), T);
        AISTrack zeroTrack = zero.getAisTrack(OTHER_MMSI);
        AISTrack missingTrack = missing.getAisTrack(OTHER_MMSI);
        zero.shutdown();
        missing.shutdown();

        // Assert
        assertEquals(T, zeroTrack.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.DYNAMIC, zeroTrack.getKindOfLastUsablePosition());
        assertNull(missingTrack.getTimeOfLastUsablePosition());
        assertNull(missingTrack.getKindOfLastUsablePosition());
        assertEquals(PositionReportKind.DYNAMIC, missingTrack.getKindOfLatestPositionReport());
    }

    //
    // Configured policy
    //

    @Test
    void policyIsGivenSnapshotPositionHeardTimeKindAndEvaluationTime() {
        // Arrange
        Instant evaluationTime = T.plusSeconds(90);
        List<Object> seen = new ArrayList<>();
        AISTracker sut = trackerWith((track, heard, kind, now) -> {
            if (now.equals(evaluationTime))
                seen.addAll(List.of(track, heard, kind, now));
            return false;
        });
        sut.update(message(T.minusSeconds(3), POSITION_1), T);
        AISTrack track = sut.getAisTrack(MMSI);

        // Act
        int deleted = sut.expireTracks(evaluationTime);
        sut.shutdown();

        // Assert
        assertEquals(0, deleted);
        assertEquals(List.of(track, T.minusSeconds(3), PositionReportKind.DYNAMIC, evaluationTime), seen);
        assertSame(track, seen.getFirst());
    }

    @Test
    void policyDecidesTheBoundaryAndStaticUpdateDoesNotRefreshPositionExpiry() {
        // Arrange
        AISTracker sut = trackerWith(POSITION_OLDER_THAN_TEN_MINUTES);
        Events events = Events.of(sut);
        sut.update(message(POSITION_1), T);
        sut.update(message(STATIC), T.plus(Duration.ofMinutes(9)));
        AISTrack track = sut.getAisTrack(MMSI);

        // Act
        int deletedAtBoundary = sut.expireTracks(T.plus(TEN_MINUTES));
        int deletedPastBoundary = sut.expireTracks(T.plus(TEN_MINUTES).plusMillis(1));
        sut.shutdown();

        // Assert
        assertEquals(T.plus(Duration.ofMinutes(9)), track.getTimeOfLastUpdate());
        assertEquals(T, track.getTimeOfLastUsablePosition());
        assertEquals(0, deletedAtBoundary);
        assertEquals(1, deletedPastBoundary);
        assertFalse(sut.isTracked(MMSI));
        assertEquals(1, events.deleted.size());
        assertSame(track, events.deleted.getFirst().getAisTrack());
    }

    @Test
    void policyReplacesDefaultRuleAlsoWhenMessagesArrive() {
        // Arrange
        AISTracker sut = trackerWith((track, heard, kind, now) -> false);
        sut.update(message(POSITION_1), T);

        // Act
        sut.update(message(OTHER_POSITION), T.plus(Duration.ofHours(5)));
        int deleted = sut.expireTracks(T.plus(Duration.ofDays(1)));
        sut.shutdown();

        // Assert
        assertEquals(0, deleted);
        assertTrue(sut.isTracked(MMSI));
    }

    @Test
    void staticOnlyTrackIsGivenToPolicyWithoutPositionHeardTimeOrKind() {
        // Arrange
        List<Object> seen = new ArrayList<>();
        AISTracker sut = trackerWith((track, heard, kind, now) -> {
            seen.add(heard == null && kind == null ? "no position" : "position");
            return heard == null && track.getTimeOfLastUpdate().isBefore(now.minus(TEN_MINUTES));
        });
        sut.update(message(T, STATIC), T);
        seen.clear();

        // Act
        int deletedEarly = sut.expireTracks(T.plus(TEN_MINUTES));
        int deletedLate = sut.expireTracks(T.plus(TEN_MINUTES).plusSeconds(1));
        sut.shutdown();

        // Assert
        assertEquals(List.of("no position", "no position"), seen);
        assertEquals(0, deletedEarly);
        assertEquals(1, deletedLate);
    }

    @Test
    void failingPolicyKeepsItsTrackAndStillExpiresTheOthers() {
        // Arrange
        Logger logger = Logger.getLogger(AISTracker.class.getName());
        Level level = logger.getLevel();
        logger.setLevel(Level.OFF);
        AISTracker sut = trackerWith((track, heard, kind, now) -> {
            if (track.getMmsi() == MMSI)
                throw new IllegalStateException("No rule for this vessel");
            return now.isAfter(T.plusSeconds(1));
        });
        Events events = Events.of(sut);
        sut.update(message(POSITION_1), T);
        sut.update(message(OTHER_POSITION), T);
        sut.update(message(BASE_STATION_1), T);

        // Act
        int deleted;
        try {
            deleted = sut.expireTracks(T.plusSeconds(2));
        } finally {
            logger.setLevel(level);
        }
        sut.shutdown();

        // Assert
        assertEquals(2, deleted);
        assertTrue(sut.isTracked(MMSI));
        assertFalse(sut.isTracked(OTHER_MMSI));
        assertFalse(sut.isTracked(BASE_STATION_MMSI));
        assertEquals(Set.of(OTHER_MMSI, BASE_STATION_MMSI), events.deleted.stream().map(event -> event.getMmsi()).collect(Collectors.toSet()));
    }

    //
    // Silent feeds and the clocks
    //

    @Test
    void expiryOnSilentFeedDoesNotMoveWallclockOrRefuseLaterMessages() {
        // Arrange
        AISTracker sut = trackerWith(POSITION_OLDER_THAN_TEN_MINUTES);
        sut.update(message(POSITION_1), T);

        // Act
        int deleted = sut.expireTracks(T.plus(Duration.ofDays(1)));
        Instant wallclock = sut.getWallclock();
        sut.update(message(POSITION_2), T.plusSeconds(1));
        sut.shutdown();

        // Assert
        assertEquals(1, deleted);
        assertEquals(T, wallclock);
        assertEquals(T.plusSeconds(1), sut.getAisTrack(MMSI).getTimeOfDynamicUpdate());
    }

    @Test
    void expiryAtLaterTimeDoesNotPostponeExpiryAsMessagesArrive() {
        // Arrange
        AISTracker sut = new AISTracker();
        sut.setTaskExecutor(new CurrentThreadExecutor());
        sut.expireTracks(T.plus(Duration.ofDays(365)));
        sut.update(message(POSITION_1), T);

        // Act
        sut.update(message(OTHER_POSITION), T.plus(Duration.ofMinutes(31)));
        sut.shutdown();

        // Assert
        assertFalse(sut.isTracked(MMSI));
        assertTrue(sut.isTracked(OTHER_MMSI));
    }

    @Test
    void scheduledExpiryDeletesTracksOnSilentFeedByItsOwnClock() {
        // Arrange
        MutableClock clock = new MutableClock(T);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults()
                .withExpiryPolicy(POSITION_OLDER_THAN_TEN_MINUTES)
                .withScheduledExpiry(Duration.ofSeconds(30), clock), scheduler);
        sut.setTaskExecutor(new CurrentThreadExecutor());
        ArgumentCaptor<Runnable> scheduled = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleWithFixedDelay(scheduled.capture(), eq(30_000_000_000L), eq(30_000_000_000L), eq(TimeUnit.NANOSECONDS));
        sut.update(message(POSITION_1), T);

        // Act
        clock.set(T.plus(TEN_MINUTES));
        scheduled.getValue().run();
        boolean trackedAtBoundary = sut.isTracked(MMSI);
        clock.set(T.plus(TEN_MINUTES).plusSeconds(30));
        scheduled.getValue().run();
        boolean trackedPastBoundary = sut.isTracked(MMSI);
        Instant wallclock = sut.getWallclock();
        sut.shutdown();

        // Assert
        assertTrue(trackedAtBoundary);
        assertFalse(trackedPastBoundary);
        assertEquals(T, wallclock);
        verify(scheduler).shutdown();
    }

    @Test
    void scheduledExpiryRunsWithoutAnyMessagesArriving() throws Exception {
        // Arrange
        CountDownLatch evaluatedTwice = new CountDownLatch(2);
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults()
                .withExpiryPolicy((track, heard, kind, now) -> {
                    evaluatedTwice.countDown();
                    return false;
                })
                .withScheduledExpiry(Duration.ofMillis(5)));
        sut.setTaskExecutor(new CurrentThreadExecutor());
        sut.update(message(POSITION_1), T);

        // Act
        boolean evaluated = evaluatedTwice.await(30, TimeUnit.SECONDS);
        sut.shutdown();

        // Assert
        assertTrue(evaluated);
        assertTrue(sut.isTracked(MMSI));
    }

    @Test
    void noExpiryIsScheduledUnlessAskedFor() {
        // Arrange
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);

        // Act
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults().withExpiryPolicy(POSITION_OLDER_THAN_TEN_MINUTES), scheduler);
        sut.shutdown();

        // Assert
        verifyNoInteractions(scheduler);
        assertThrows(IllegalArgumentException.class, () -> AISTrackerOptions.defaults().withScheduledExpiry(Duration.ZERO));
    }

    @Test
    void expiryIsRefusedAfterShutdownAndWithoutEvaluationTime() {
        // Arrange
        AISTracker sut = new AISTracker();

        // Act
        Executable withoutTime = () -> sut.expireTracks(null);
        sut.shutdown();

        // Assert
        assertThrows(NullPointerException.class, withoutTime::execute);
        assertThrows(IllegalStateException.class, () -> sut.expireTracks(T));
    }

    @Test
    void expiryCheckOutlastingShutdownDeletesNothingRatherThanDeletingWithoutEvent() throws Exception {
        // Arrange
        CountDownLatch judging = new CountDownLatch(1);
        CountDownLatch shutDown = new CountDownLatch(1);
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults().withExpiryPolicy((track, heard, kind, now) -> {
            judging.countDown();
            try {
                shutDown.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return true;
        }));
        Events events = Events.of(sut);
        Thread updater = new Thread(() -> sut.update(message(POSITION_1), T));
        sut.setTaskExecutor(new CurrentThreadExecutor());
        updater.start();
        judging.await(30, TimeUnit.SECONDS);

        // Act: the check asked for by the update is still judging when the tracker has shut down
        sut.shutdown();
        shutDown.countDown();
        updater.join();

        // Assert
        assertTrue(sut.isTracked(MMSI));
        assertTrue(events.deleted.isEmpty());
    }

    private interface Executable {
        void execute();
    }

    //
    // Decisions against tracks which change meanwhile
    //

    @Test
    void decisionDoesNotDeleteTrackUpdatedWhileItWasJudged() {
        // Arrange
        AISTracker[] tracker = new AISTracker[1];
        Instant evaluationTime = T.plus(Duration.ofHours(1));
        AISTracker sut = trackerWith((track, heard, kind, now) -> {
            if (now.equals(evaluationTime) && track.getTimeOfDynamicUpdate().equals(T))
                tracker[0].update(message(POSITION_2), T.plusSeconds(1));
            return now.equals(evaluationTime);
        });
        tracker[0] = sut;
        Events events = Events.of(sut);
        sut.update(message(POSITION_1), T);

        // Act
        int deletedWhileUpdated = sut.expireTracks(evaluationTime);
        AISTrack newerTrack = sut.getAisTrack(MMSI);
        int deletedAfterwards = sut.expireTracks(evaluationTime);
        sut.shutdown();

        // Assert
        assertEquals(0, deletedWhileUpdated);
        assertEquals(T.plusSeconds(1), newerTrack.getTimeOfDynamicUpdate());
        assertEquals(1, deletedAfterwards);
        assertEquals(1, events.deleted.size());
        assertSame(newerTrack, events.deleted.getFirst().getAisTrack());
    }

    @Test
    void decisionDoesNotDeleteTrackCreatedAnewAfterDeletionAndEachDeletionIsOneEvent() {
        // Arrange
        AISTracker[] tracker = new AISTracker[1];
        Instant evaluationTime = T.plus(Duration.ofHours(1));
        AtomicBoolean deleteAndRecreate = new AtomicBoolean(true);
        AISTracker sut = trackerWith((track, heard, kind, now) -> {
            if (now.equals(evaluationTime) && deleteAndRecreate.compareAndSet(true, false)) {
                // While the first track is judged, another evaluation deletes it and the vessel is heard again
                tracker[0].expireTracks(evaluationTime);
                tracker[0].update(message(POSITION_2), T.plusSeconds(1));
            }
            return now.equals(evaluationTime);
        });
        tracker[0] = sut;
        Events events = Events.of(sut);
        sut.update(message(POSITION_1), T);
        AISTrack firstTrack = sut.getAisTrack(MMSI);

        // Act
        int deletedByOvertakenDecision = sut.expireTracks(evaluationTime);
        AISTrack secondTrack = sut.getAisTrack(MMSI);
        int deletedAfterwards = sut.expireTracks(evaluationTime);
        sut.shutdown();

        // Assert
        assertEquals(0, deletedByOvertakenDecision);
        assertNotSame(firstTrack, secondTrack);
        assertEquals(T.plusSeconds(1), secondTrack.getTimeOfDynamicUpdate());
        assertTrue(secondTrack.getDynamicDataHistory().isEmpty());
        assertEquals(1, deletedAfterwards);
        assertEquals(2, events.created.size());
        assertEquals(2, events.deleted.size());
        assertEquals(Set.of(firstTrack, secondTrack), events.deleted.stream().map(event -> event.getAisTrack()).collect(Collectors.toSet()));
        assertNotEquals(events.deleted.get(0).getEventId(), events.deleted.get(1).getEventId());
    }

    @Test
    void decisionDoesNotDeleteTrackReplacedByHistoryPruning() {
        // Arrange
        AISTracker[] tracker = new AISTracker[1];
        Instant evaluationTime = T.plus(Duration.ofHours(1));
        AtomicBoolean prune = new AtomicBoolean(true);
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults()
                .withDynamicDataHistoryMaxAge(TEN_MINUTES)
                .withExpiryPolicy((track, heard, kind, now) -> {
                    if (now.equals(evaluationTime) && track.getMmsi() == MMSI && prune.compareAndSet(true, false))
                        tracker[0].update(message(OTHER_POSITION), T.plus(Duration.ofMinutes(11)));
                    return now.equals(evaluationTime) && track.getMmsi() == MMSI;
                }));
        sut.setTaskExecutor(new CurrentThreadExecutor());
        tracker[0] = sut;
        sut.update(message(POSITION_1), T);
        sut.update(message(POSITION_2), T.plusSeconds(60));
        AISTrack judgedTrack = sut.getAisTrack(MMSI);

        // Act
        int deleted = sut.expireTracks(evaluationTime);
        AISTrack prunedTrack = sut.getAisTrack(MMSI);
        sut.shutdown();

        // Assert
        assertEquals(0, deleted);
        assertNotSame(judgedTrack, prunedTrack);
        assertTrue(judgedTrack.getDynamicDataHistory().containsKey(T));
        assertTrue(prunedTrack.getDynamicDataHistory().isEmpty());
        assertEquals(T.plusSeconds(60), prunedTrack.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.DYNAMIC, prunedTrack.getKindOfLastUsablePosition());
    }

    //
    // Concurrency
    //

    @Test
    void anotherThreadCanUpdateTrackerWhilePolicyIsJudging() {
        // Arrange
        AISTracker[] tracker = new AISTracker[1];
        AtomicBoolean updateFinished = new AtomicBoolean(false);
        AtomicBoolean updateOnce = new AtomicBoolean(true);
        AISTracker sut = trackerWith((track, heard, kind, now) -> {
            if (updateOnce.compareAndSet(true, false)) {
                Thread other = new Thread(() -> tracker[0].update(message(OTHER_POSITION), T.plusSeconds(1)));
                other.start();
                try {
                    other.join(TimeUnit.SECONDS.toMillis(30));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                updateFinished.set(!other.isAlive());
            }
            return false;
        });
        tracker[0] = sut;

        // Act: the first update asks for an expiry check, which the executor runs in the updating thread
        sut.update(message(POSITION_1), T);
        sut.shutdown();

        // Assert
        assertTrue(updateFinished.get(), "The policy was judging with the tracker locked");
        assertTrue(sut.isTracked(OTHER_MMSI));
    }

    @Test
    void concurrentEvaluationsDeleteEachTrackOnceWithOneIdentifiableEvent() throws Exception {
        // Arrange
        int numberOfThreads = 8;
        AISTracker sut = new AISTracker();
        sut.setTaskExecutor(new CurrentThreadExecutor());
        Events events = Events.of(sut);
        try (InputStream recording = Thread.currentThread().getContextClassLoader().getResourceAsStream("ais-sample-1.nmea")) {
            for (AISMessage message : AISMessageDecoder.decode(recording)) {
                try {
                    sut.update(message, T);
                } catch (IllegalArgumentException invalidMmsi) {
                    // The recording holds a message with MMSI 0, which the tracker refuses
                }
            }
        }
        int numberOfTracks = sut.getNumberOfAisTracks();
        CyclicBarrier start = new CyclicBarrier(numberOfThreads);
        AtomicInteger deleted = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();

        // Act
        for (int i = 0; i < numberOfThreads; i++) {
            Thread thread = new Thread(() -> {
                try {
                    start.await();
                    deleted.addAndGet(sut.expireTracks(T.plus(Duration.ofMinutes(31))));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads)
            thread.join();
        sut.shutdown();

        // Assert
        Set<UUID> eventIds = events.deleted.stream().map(event -> event.getEventId()).collect(Collectors.toSet());
        Set<Long> mmsis = events.deleted.stream().map(event -> event.getMmsi()).collect(Collectors.toSet());
        assertTrue(numberOfTracks > 500);
        assertEquals(0, sut.getNumberOfAisTracks());
        assertEquals(numberOfTracks, deleted.get());
        assertEquals(numberOfTracks, events.deleted.size());
        assertEquals(numberOfTracks, eventIds.size());
        assertEquals(numberOfTracks, mmsis.size());
    }
}
