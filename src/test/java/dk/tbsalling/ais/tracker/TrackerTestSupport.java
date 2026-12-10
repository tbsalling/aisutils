package dk.tbsalling.ais.tracker;

import com.google.common.eventbus.Subscribe;
import dk.tbsalling.ais.tracker.events.AisTrackCreatedEvent;
import dk.tbsalling.ais.tracker.events.AisTrackDeletedEvent;
import dk.tbsalling.ais.tracker.events.AisTrackDynamicsUpdatedEvent;
import dk.tbsalling.ais.tracker.events.AisTrackEvent;
import dk.tbsalling.ais.tracker.events.AisTrackUpdatedEvent;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.ais.messages.AISMessageFactory;
import dk.tbsalling.aismessages.nmea.messages.NMEAMessage;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Messages and helpers shared by the tracker tests.
 */
final class TrackerTestSupport {

    /** Three position reports from the same Class A vessel. */
    static final String POSITION_1 = "!AIVDM,1,1,,B,33AkSB5000PhAltPoTK;@1GL0000,0*1B";
    static final String POSITION_2 = "!AIVDM,1,1,,A,13AkSB0000PhAmHPoTNeoQF@0H6>,0*4B";
    static final String POSITION_3 = "!AIVDM,1,1,,A,13AkSB0000PhAmHPoTNcp1Fp0D17,0*00";
    /** Static data of the vessel of POSITION_1, 2 and 3. */
    static final String[] STATIC = {
            "!AIVDM,2,1,7,A,53AkSB02=:9TuaaR2210uDj0htELDptE8r22221J40=5562kN81TQA1DRBlj,0*1D",
            "!AIVDM,2,2,7,A,0ES`8888880,2*65"
    };

    /** Position reports from another vessel, MMSI 367524080: one precise, one at 0,0 and one without a position. */
    static final String OTHER_POSITION = "!AIVDM,1,1,,A,15NOpt0P1s1N<:LOjPDllgwp0000,0*61";
    static final String OTHER_POSITION_ZERO = "!AIVDM,1,1,,A,15NOpt0P0000000000000?wp0000,0*4F";
    static final String OTHER_POSITION_MISSING = "!AIVDM,1,1,,A,15NOpt0P?w<tSF0l4Q@>4?wp0000,0*19";
    static final long OTHER_MMSI = 367524080L;

    /** Two reports from the base station with MMSI 2573425. */
    static final String BASE_STATION_1 = "!AIVDM,1,1,,A,402M4L@000Htt12>B0VPVH700`Ct,0*2A";
    static final String BASE_STATION_2 = "!AIVDM,1,1,,B,402M4L@000Htt12>B0VPVH700`E7,0*6C";
    static final long BASE_STATION_MMSI = 2573425L;
    /** A report from the base station with MMSI 2242123, without a position. */
    static final String BASE_STATION_WITHOUT_POSITION = "!AIVDM,1,1,,A,4028nBiuhoHtt<tSF0l4Q@700PS:,0*7D";
    static final long BASE_STATION_WITHOUT_POSITION_MMSI = 2242123L;

    static final Instant T = Instant.parse("2026-01-01T00:00:00Z");

    private TrackerTestSupport() {
    }

    /**
     * @param received the reception time in the metadata of the message; may be null.
     */
    static AISMessage message(Instant received, String... sentences) {
        NMEAMessage[] nmeaMessages = Arrays.stream(sentences).map(NMEAMessage::new).toArray(NMEAMessage[]::new);
        return AISMessageFactory.create(received, "test", null, nmeaMessages);
    }

    /** A message without a reception time in its metadata. */
    static AISMessage message(String... sentences) {
        return message(null, sentences);
    }

    static long mmsiOf(String... sentences) {
        return message(sentences).getSourceMmsi().getMmsi();
    }

    /**
     * Collects the track events of a tracker. Events are delivered asynchronously; they have all arrived when
     * {@link AISTracker#shutdown()} has returned.
     */
    static final class Events {
        final List<AisTrackCreatedEvent> created = new CopyOnWriteArrayList<>();
        final List<AisTrackUpdatedEvent> updated = new CopyOnWriteArrayList<>();
        final List<AisTrackDynamicsUpdatedEvent> dynamicsUpdated = new CopyOnWriteArrayList<>();
        final List<AisTrackDeletedEvent> deleted = new CopyOnWriteArrayList<>();

        static Events of(AISTracker tracker) {
            Events events = new Events();
            tracker.registerSubscriber(events);
            return events;
        }

        @Subscribe
        public void on(AisTrackEvent event) {
            switch (event) {
                case AisTrackCreatedEvent e -> created.add(e);
                case AisTrackUpdatedEvent e -> updated.add(e);
                case AisTrackDynamicsUpdatedEvent e -> dynamicsUpdated.add(e);
                case AisTrackDeletedEvent e -> deleted.add(e);
                default -> throw new IllegalStateException("Unexpected event: " + event);
            }
        }
    }

    /** A clock which only moves when it is told to. */
    static final class MutableClock extends Clock {
        private volatile Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void set(Instant instant) {
            this.instant = instant;
        }

        @Override
        public Instant instant() {
            return instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
