package dk.tbsalling.ais.tracker;

import dk.tbsalling.ais.tracker.TrackerTestSupport.Events;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.ais.messages.BaseStationReport;
import dk.tbsalling.aismessages.ais.messages.DynamicDataReport;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static dk.tbsalling.ais.tracker.TrackerTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AISTrackerBaseStationTest {

    @Test
    void baseStationIsTrackedByExistingConstructorWithReportTimestampAndCoordinates() {
        // Arrange
        AISTracker sut = new AISTracker();
        Events events = Events.of(sut);
        Instant heard = T.minusSeconds(5);
        BaseStationReport report = (BaseStationReport) message(heard, BASE_STATION_1);

        // Act
        sut.update(report, T);
        AISTrack track = sut.getAisTrack(BASE_STATION_MMSI);
        sut.shutdown();

        // Assert
        assertEquals(BASE_STATION_MMSI, track.getMmsi());
        assertSame(report, track.getBaseStationReport());
        assertEquals(T, track.getTimeOfBaseStationUpdate());
        assertEquals(T, track.getTimeOfLastUpdate());
        assertEquals(report.getLatitude(), track.getLatitude(), 0.0);
        assertEquals(report.getLongitude(), track.getLongitude(), 0.0);
        assertEquals(67.3, track.getLatitude(), 1e-6);
        assertEquals(14.466667, track.getLongitude(), 1e-6);
        assertEquals(heard, track.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.BASE_STATION, track.getKindOfLastUsablePosition());
        assertEquals(PositionReportKind.BASE_STATION, track.getKindOfLatestPositionReport());
        assertNull(track.getStaticDataReport());
        assertNull(track.getDynamicDataReport());
        assertNotNull(track.toString());
        assertEquals(1, events.created.size());
        assertSame(track, events.created.getFirst().getAisTrack());
    }

    @Test
    void laterBaseStationReportUpdatesTrackWithNormalLifecycleEvents() {
        // Arrange
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults());
        Events events = Events.of(sut);
        AISMessage second = message(BASE_STATION_2);
        sut.update(message(BASE_STATION_1), T);

        // Act
        sut.update(second, T.plusSeconds(10));
        AISTrack track = sut.getAisTrack(BASE_STATION_MMSI);
        int deleted = sut.expireTracks(T.plusSeconds(10).plus(Duration.ofMinutes(31)));
        sut.shutdown();

        // Assert
        assertSame(second, track.getBaseStationReport());
        assertEquals(T.plusSeconds(10), track.getTimeOfBaseStationUpdate());
        assertEquals(T.plusSeconds(10), track.getTimeOfLastUsablePosition());
        assertEquals(1, deleted);
        assertEquals(1, events.created.size());
        assertEquals(1, events.updated.size());
        assertEquals(1, events.dynamicsUpdated.size());
        assertSame(track, events.dynamicsUpdated.getFirst().getAisTrack());
        assertEquals(1, events.deleted.size());
        assertSame(track, events.deleted.getFirst().getAisTrack());
    }

    @Test
    void baseStationIsIgnoredWhenTrackingIsDisabled() {
        // Arrange
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults().withBaseStationsTracked(false));
        Events events = Events.of(sut);

        // Act
        sut.update(message(BASE_STATION_1), T);
        sut.shutdown();

        // Assert
        assertFalse(sut.isTracked(BASE_STATION_MMSI));
        assertEquals(0, sut.getNumberOfAisTracks());
        assertTrue(events.created.isEmpty());
    }

    @Test
    void baseStationWithoutPositionIsTrackedWithoutCoordinatesOrUsablePosition() {
        // Arrange
        AISTracker sut = new AISTracker();

        // Act
        sut.update(message(T, BASE_STATION_WITHOUT_POSITION), T);
        AISTrack track = sut.getAisTrack(BASE_STATION_WITHOUT_POSITION_MMSI);
        sut.shutdown();

        // Assert
        assertNotNull(track.getBaseStationReport());
        assertNull(track.getLatitude());
        assertNull(track.getLongitude());
        assertNull(track.getTimeOfLastUsablePosition());
        assertNull(track.getKindOfLastUsablePosition());
        assertEquals(PositionReportKind.BASE_STATION, track.getKindOfLatestPositionReport());
    }

    @Test
    void laterAcceptedReportGivesCoordinatesWhenDifferentKindsShareTimestamp() {
        // Arrange
        AISMessage vesselReport = message(POSITION_1);
        BaseStationReport stationReport = stationReportFor(vesselReport, 10.0, 20.0);
        AISTracker vesselThenStation = new AISTracker();
        AISTracker stationThenVessel = new AISTracker();

        // Act
        vesselThenStation.update(vesselReport, T);
        vesselThenStation.update(stationReport, T);
        stationThenVessel.update(stationReport, T);
        stationThenVessel.update(vesselReport, T);
        AISTrack stationLast = vesselThenStation.getAisTrack(mmsiOf(POSITION_1));
        AISTrack vesselLast = stationThenVessel.getAisTrack(mmsiOf(POSITION_1));
        vesselThenStation.shutdown();
        stationThenVessel.shutdown();

        // Assert
        assertEquals(10.0, stationLast.getLatitude(), 0.0);
        assertEquals(20.0, stationLast.getLongitude(), 0.0);
        assertEquals(PositionReportKind.BASE_STATION, stationLast.getKindOfLastUsablePosition());
        assertSame(vesselReport, stationLast.getDynamicDataReport());
        assertEquals(((DynamicDataReport) vesselReport).getLatitude(), vesselLast.getLatitude(), 0.0);
        assertEquals(((DynamicDataReport) vesselReport).getLongitude(), vesselLast.getLongitude(), 0.0);
        assertEquals(PositionReportKind.DYNAMIC, vesselLast.getKindOfLastUsablePosition());
        assertSame(stationReport, vesselLast.getBaseStationReport());
    }

    @Test
    void laterReportWithoutPositionHidesCoordinatesButKeepsLastUsablePosition() {
        // Arrange
        AISMessage vesselReport = message(POSITION_1);
        BaseStationReport stationReport = stationReportFor(vesselReport, Double.NaN, Double.NaN);
        AISTracker sut = new AISTracker();
        sut.update(vesselReport, T);

        // Act
        sut.update(stationReport, T);
        AISTrack track = sut.getAisTrack(mmsiOf(POSITION_1));
        sut.shutdown();

        // Assert
        assertNull(track.getLatitude());
        assertNull(track.getLongitude());
        assertEquals(PositionReportKind.BASE_STATION, track.getKindOfLatestPositionReport());
        assertEquals(T, track.getTimeOfLastUsablePosition());
        assertEquals(PositionReportKind.DYNAMIC, track.getKindOfLastUsablePosition());
    }

    /**
     * Two Dutch base stations as heard live on 2026-12-10, with the times they were heard. Station 2444047 reports
    ﬁ * its position twice and is then only heard with a data link management message, which carries no position.
     */
    private static final String[][] LIVE_FEED = {
            {"2026-12-10T09:19:35.711Z", "!AIVDM,1,1,,B,402E:s1vc59CS0E286N0gbo00L7d,0*65"},
            {"2026-12-10T09:19:45.704Z", "!AIVDM,1,1,,A,402E;3ivc59CePEH<fMlHU?02<<<,0*31"},
            {"2026-12-10T09:19:45.705Z", "!AIVDM,1,1,,A,402E:s1vc59Ce0E286N0gbo00L7k,0*5F"},
            {"2026-12-10T09:19:55.679Z", "!AIVDM,1,1,,B,402E;3ivc59CoPEH<fMlHU?02HPU,0*49"},
            {"2026-12-10T09:19:55.680Z", "!AIVDM,1,1,,B,402E:s1vc59Co0E286N0gbo00L7r,0*4F"},
            {"2026-12-10T09:20:05.148Z", "!AIVDM,1,1,,A,D02E;3h00N001DNfp0,4*12"},
            {"2026-12-10T09:20:05.746Z", "!AIVDM,1,1,,A,402E:s1vc59D50E286N0gbo00H3C,0*20"}
    };

    @Test
    void liveBaseStationsAreFollowedByReceptionTimeAndExpireWhenTheirPositionFallsSilent() {
        // Arrange
        Duration maxAge = Duration.ofSeconds(15);
        AISTracker sut = new AISTracker(AISTrackerOptions.defaults()
                .withExpiryPolicy((track, heard, kind, now) -> heard.isBefore(now.minus(maxAge))));
        sut.setTaskExecutor(new CurrentThreadExecutor());
        Events events = Events.of(sut);

        // Act
        for (String[] reception : LIVE_FEED)
            sut.update(message(Instant.parse(reception[0]), reception[1]));
        AISTrack silentStation = sut.getAisTrack(2444047L);
        AISTrack reportingStation = sut.getAisTrack(2444012L);
        int deleted = sut.expireTracks(Instant.parse("2026-12-10T09:20:12Z"));
        boolean silentStationTracked = sut.isTracked(2444047L);
        boolean reportingStationTracked = sut.isTracked(2444012L);
        sut.shutdown();

        // Assert
        assertEquals(52.111607, silentStation.getLatitude(), 1e-6);
        assertEquals(4.670118, silentStation.getLongitude(), 1e-6);
        assertEquals(Instant.parse("2026-12-10T09:19:55.679Z"), silentStation.getTimeOfLastUsablePosition());
        assertEquals(Instant.parse("2026-12-10T09:19:55.679Z"), silentStation.getTimeOfBaseStationUpdate());
        assertEquals(52.449138, reportingStation.getLatitude(), 1e-6);
        assertEquals(4.594778, reportingStation.getLongitude(), 1e-6);
        assertEquals(Instant.parse("2026-12-10T09:20:05.746Z"), reportingStation.getTimeOfLastUsablePosition());
        assertEquals(1, deleted);
        assertFalse(silentStationTracked);
        assertTrue(reportingStationTracked);
        assertEquals(2, events.created.size());
        assertEquals(4, events.updated.size());
        assertEquals(4, events.dynamicsUpdated.size());
        assertEquals(1, events.deleted.size());
        assertSame(silentStation, events.deleted.getFirst().getAisTrack());
    }

    /** A base station report with the MMSI of another message; recordings hold no MMSI sending both kinds. */
    private static BaseStationReport stationReportFor(AISMessage sameMmsi, double latitude, double longitude) {
        BaseStationReport report = mock(BaseStationReport.class);
        when(report.getSourceMmsi()).thenReturn(sameMmsi.getSourceMmsi());
        when(report.getLatitude()).thenReturn(latitude);
        when(report.getLongitude()).thenReturn(longitude);
        return report;
    }
}
