package dk.tbsalling.ais.filter;

import dk.tbsalling.ais.tracker.AISTrack;
import dk.tbsalling.ais.tracker.AISTracker;
import dk.tbsalling.aismessages.AISMessageDecoder;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The filter language asked of tracks, and of messages, for the vessel fields, lists, not and parentheses. */
public class TrackFilterTest {

    /** Class A position of 219777000, 7.1 knots. */
    static final String POSITION = "!AIVDM,1,1,,A,33AV7r3Oi70n?hpON9aei@4:01mP,0*08";
    /** Message 5 of 219777000: CAMILLA HOEJ, call sign OWIJ, IMO 7236311. */
    static final String[] STATIC = {
            "!AIVDM,2,1,7,B,53AV7r41fJeLuLTb220<4lThh60PtDb22222220V3`;666F70812mSl`,0*0C",
            "!AIVDM,2,2,7,B,888888888888880,2*20"};
    /** Class B position of 219012003. */
    static final String CLASS_B_POSITION = "!AIVDM,1,1,,A,B3@oK`h00@>Jo87v81E3gwgUoP06,0*7D";
    /** Aid to navigation 992111842: WIND FARM BALTIC1NE. */
    static final String ATON = "!AIVDM,1,1,,B,E>j9dpQcTW2@30a6h10V:4QpW2P0M3:J?`DD000003vP10,4*6A";

    private AISTracker tracker;
    private Instant clock = Instant.parse("2026-01-01T00:00:00Z");

    @BeforeEach
    public void setUp() {
        tracker = new AISTracker(msg -> true, Duration.ZERO);
    }

    static AISMessage decode(String... sentences) {
        return AISMessageDecoder.decode(sentences).get(0);
    }

    private AISTrack track(long mmsi, AISMessage... messages) {
        for (AISMessage message : messages) {
            clock = clock.plusSeconds(1);
            tracker.update(message, clock);
        }
        return tracker.getAisTrack(mmsi);
    }

    private AISTrack camilla() {
        return track(219777000, decode(POSITION), decode(STATIC));
    }

    private static boolean passes(String expression, AISTrack track) {
        return FilterFactory.newTrackFilter(expression).test(track);
    }

    // ---- tracks ----

    @Test
    public void aTrackIsJudgedByItsStaticData() {
        AISTrack track = camilla();
        assertTrue(passes("name = 'CAMILLA HOEJ'", track));
        assertTrue(passes("name = \"camilla hoej\"", track), "case does not matter");
        assertFalse(passes("name != 'CAMILLA HOEJ'", track));
        assertTrue(passes("name != 'SOMETHING ELSE'", track));
        assertTrue(passes("callsign = 'OWIJ'", track));
        assertTrue(passes("imo = 7236311", track));
        assertTrue(passes("imo in (1, 7236311)", track));
        assertFalse(passes("imo not in (1, 7236311)", track));
        assertTrue(passes("imo >= 7000000 and imo < 8000000", track));
    }

    @Test
    public void aTrackIsJudgedByItsLatestPosition() {
        AISTrack track = camilla();
        assertTrue(passes("sog > 7.0 and sog < 7.2", track));
        assertTrue(passes("sog = 7.1", track));
        assertTrue(passes("lat > 50 and lat < 60 and lng > 5 and lng < 15", track));
        assertFalse(passes("sog > 10", track));
        assertTrue(passes("mmsi = 219777000", track));
        assertTrue(passes("mmsi in (1, 219777000)", track));
    }

    @Test
    public void namesMatchPatterns() {
        AISTrack track = camilla();
        assertTrue(passes("name like 'CAMILLA*'", track));
        assertTrue(passes("name like '*hoej'", track));
        assertTrue(passes("name like 'CAMILL? HOEJ'", track));
        assertTrue(passes("name like '*'", track));
        assertFalse(passes("name like 'CAMILLA'", track), "a pattern must match the whole name");
        assertFalse(passes("name like 'CAMILLA?HOEJ?'", track));
        assertTrue(passes("name not like 'MAERSK*'", track));
        assertFalse(passes("name not like 'CAM*'", track));
        assertTrue(passes("name like 'C.MILLA*' or name like 'CAMILLA (HOEJ'  or name = 'CAMILLA HOEJ'", track),
                "characters that mean something in a regular expression are taken literally");
        assertFalse(passes("name like 'C.MILLA*'", track));
        assertTrue(passes("name in ('ALFA', 'Camilla Hoej')", track));
        assertFalse(passes("name not in ('ALFA', 'Camilla Hoej')", track));
    }

    @Test
    public void theCountryCodeIsReadFromTheMmsi() {
        AISTrack track = camilla();
        assertTrue(passes("mid = 219", track));
        assertTrue(passes("mid in (219, 220)", track));
        assertFalse(passes("mid = 220", track));
        assertTrue(passes("mid = 211", track(992111842, decode(ATON))), "an aid to navigation is 99MIDxxxx");
        assertEquals(219, Mid.of(219777000));
        assertEquals(219, Mid.of(2190075), "a coast station is 00MIDxxxx");
        assertEquals(219, Mid.of(111219501), "a rescue aircraft is 111MIDxxx");
        assertEquals(219, Mid.of(21912345), "a group of ships is 0MIDxxxxx");
        assertEquals(null, Mid.of(970012345), "a search and rescue transmitter has none");
        assertEquals(null, Mid.of(0));
        assertEquals(null, Mid.of(1234567890123L));
    }

    @Test
    public void whatIsNotKnownDoesNotMatch() {
        AISTrack positionOnly = track(219012003, decode(CLASS_B_POSITION));
        assertFalse(passes("name = 'X'", positionOnly));
        assertFalse(passes("name != 'X'", positionOnly), "nor does it differ: the name is not known");
        assertFalse(passes("name like '*'", positionOnly));
        assertFalse(passes("name not like 'X*'", positionOnly));
        assertFalse(passes("imo > 0", positionOnly));
        assertFalse(passes("imo not in (1, 2)", positionOnly));
        assertFalse(passes("type = 35", positionOnly));
        assertTrue(passes("not name like 'X*'", positionOnly), "but 'not' turns a no into a yes");
        assertTrue(passes("mmsi = 219012003 and sog < 1", positionOnly));

        AISTrack staticOnly = track(219777000, decode(STATIC));
        assertFalse(passes("sog > 0 or sog <= 0", staticOnly));
        assertTrue(passes("name like 'CAMILLA*'", staticOnly));
        assertFalse(FilterFactory.newTrackFilter("mmsi > 0").test(null));
    }

    @Test
    public void anAidToNavigationHasANameAndAPosition() {
        AISTrack aton = track(992111842, decode(ATON));
        assertTrue(passes("name like 'WIND FARM*'", aton));
        assertTrue(passes("lat > 50 and lat < 60", aton));
    }

    @Test
    public void notAndParentheses() {
        AISTrack track = camilla();
        assertTrue(passes("not sog > 10", track));
        assertFalse(passes("not (sog > 7.0 and mid = 219)", track));
        assertTrue(passes("not (sog > 10) and mid = 219", track));
        assertTrue(passes("! mmsi = 1", track));
        assertFalse(passes("not not sog > 10", track));
        // 'and' binds tighter than 'or', whichever comes first
        assertTrue(passes("mmsi = 219777000 or mmsi = 1 and mmsi = 2", track));
        assertTrue(passes("mmsi = 1 and mmsi = 2 or mmsi = 219777000", track));
        assertFalse(passes("(mmsi = 219777000 or mmsi = 1) and mmsi = 2", track));
        assertFalse(passes("mmsi = 2 and (mmsi = 1 or mmsi = 219777000)", track));
        assertTrue(passes("((mmsi in 1, 219777000))", track), "a list may still be written without parentheses");
        assertTrue(passes("(mmsi in (1, 219777000)) and (name in ('CAMILLA HOEJ'))", track));
        assertTrue(passes("NOT mmsi IN (1) AND mmsi NOT IN (2) OR mmsi = 3", track));
        // as lenient about a list's parentheses as the language has always been
        assertTrue(passes("mmsi in (1, 219777000", track));
        assertTrue(passes("mmsi in 1, 219777000) and sog > 1", track));
        assertTrue(passes("(mmsi in (1, 219777000) or mmsi in 5, 6) and (sog > 1)", track));
    }

    @Test
    public void aVesselHeardWithBothTransponderClassesKeepsBoth() {
        // Class A positions and a Class B static report: common on live data.
        AISTrack track = track(219777000, decode(POSITION), decode(message24A(219777000, "MHV 815 KUREREN")));
        assertEquals("MHV 815 KUREREN", track.getShipName());
        assertTrue(passes("name like 'MHV 8*' and sog > 7.0", track));
        // ...and the other way around
        track = track(219777000, decode(POSITION));
        assertEquals("MHV 815 KUREREN", track.getShipName());
        assertTrue(passes("name like 'MHV 8*' and sog > 7.0", track));
    }

    // ---- lists ----

    @Test
    public void aListKeptByTheCallerCanBeNamed() {
        Map<String, Collection<?>> lists = new HashMap<>();
        lists.put("watched", Set.of(7236311, 9999999));
        lists.put("mixed-numbers", List.of("219777000", " 7236311 ", 5L, "not a number"));
        lists.put("names", List.of("alfa", "Camilla Hoej "));
        AISTrack track = camilla();

        assertTrue(FilterFactory.newTrackFilter("imo in list(watched)", lists::get).test(track));
        assertFalse(FilterFactory.newTrackFilter("imo not in list(watched)", lists::get).test(track));
        assertTrue(FilterFactory.newTrackFilter("mmsi in list(mixed-numbers) and imo in list('mixed-numbers')", lists::get).test(track));
        assertTrue(FilterFactory.newTrackFilter("name in list(names)", lists::get).test(track));
        assertFalse(FilterFactory.newTrackFilter("callsign in list(names)", lists::get).test(track));
        assertTrue(FilterFactory.newTrackFilter("mid in list(watched) or imo in list(watched)", lists::get).test(track));
    }

    @Test
    public void aListThatIsReplacedTakesEffectAtOnce() {
        Map<String, Collection<?>> lists = new HashMap<>();
        lists.put("watched", Set.of(1));
        Predicate<AISTrack> filter = FilterFactory.newTrackFilter("imo in list(watched)", lists::get);
        AISTrack track = camilla();

        assertFalse(filter.test(track));
        lists.put("watched", Set.of(1, 7236311));
        assertTrue(filter.test(track));
        lists.put("watched", Set.of());
        assertFalse(filter.test(track));
        lists.remove("watched");
        assertFalse(filter.test(track), "a list that disappears is an empty list");
    }

    @Test
    public void aListThatDoesNotExistIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> FilterFactory.newTrackFilter("sog > 1 and imo in list(nowhere)", name -> null));
        assertTrue(e.getMessage().contains("there is no list named 'nowhere'"), e.getMessage());
        assertTrue(e.getMessage().contains("position 19"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> FilterFactory.newTrackFilter("imo in list(nowhere)"));
        assertThrows(IllegalArgumentException.class, () -> FilterFactory.newExpressionFilter("imo in list(nowhere)"));
    }

    // ---- what a track filter cannot do, and malformed expressions ----

    @Test
    public void msgidCannotBeAskedOfATrack() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> FilterFactory.newTrackFilter("sog > 1 or msgid = 5"));
        assertTrue(e.getMessage().contains("msgid cannot be used on tracks"), e.getMessage());
        assertTrue(e.getMessage().contains("position 11"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> FilterFactory.newTrackFilter("msgid in (1, 2)"));
    }

    @Test
    public void malformedExpressionsAreRejected() {
        for (String bad : new String[] {"", "name = CAMILLA", "name > 'A'", "name like MHV*", "imo = 'x'", "imo like '9*'",
                "(sog > 1", "sog > 1)", "not", "name in (1, 2)", "imo in ('a')", "speed > 5", "mmsi = 99999999999", "list(x)"}) {
            assertThrows(IllegalArgumentException.class, () -> FilterFactory.newTrackFilter(bad, name -> List.of()), bad);
        }
    }

    // ---- messages ----

    @Test
    public void aStaticMessageIsJudgedByWhatItCarries() {
        Predicate<AISMessage> filter = FilterFactory.newExpressionFilter("name like 'CAMILLA*' and imo = 7236311 and callsign = 'OWIJ'");
        assertTrue(filter.test(decode(STATIC)));
        assertFalse(FilterFactory.newExpressionFilter("name like 'MAERSK*'").test(decode(STATIC)));
    }

    @Test
    public void aPositionMessageIsJudgedByWhatItsVesselHasTold() {
        Predicate<AISMessage> filter = FilterFactory.newExpressionFilter("name like 'CAMILLA*'");
        assertFalse(filter.test(decode(POSITION)), "the name is not known yet");
        assertTrue(filter.test(decode(STATIC)));
        assertTrue(filter.test(decode(POSITION)), "now it is");
        assertFalse(filter.test(decode(CLASS_B_POSITION)), "another vessel");
    }

    @Test
    public void messagesCanCombineMessageTypeAndVessel() {
        Predicate<AISMessage> filter = FilterFactory.newExpressionFilter("msgid = 3 and mid = 219 and not imo in list(banned)", name -> Set.of(1));
        assertTrue(filter.test(decode(POSITION)));
        assertFalse(filter.test(decode(STATIC)));
    }

    @Test
    public void aMessageOfAVesselHeardWithBothClassesIsStillJudged() {
        Predicate<AISMessage> filter = FilterFactory.newExpressionFilter("sog > 7.0 and name like 'MHV*'");
        assertFalse(filter.test(decode(POSITION)));
        assertTrue(filter.test(decode(message24A(219777000, "MHV 815 KUREREN"))), "judged by the position told earlier");
        assertTrue(filter.test(decode(POSITION)));
    }

    // ---- helpers ----

    /** Builds a Message 24 Part A (Class B static data: the name) as an NMEA sentence. */
    static String message24A(int mmsi, String name) {
        StringBuilder bits = new StringBuilder();
        append(bits, 24, 6);
        append(bits, 0, 2);
        append(bits, mmsi, 30);
        append(bits, 0, 2); // part A
        for (int i = 0; i < 20; i++) {
            char c = i < name.length() ? name.charAt(i) : '@';
            append(bits, c >= 64 ? c - 64 : c, 6);
        }
        append(bits, 0, 8);
        StringBuilder payload = new StringBuilder();
        for (int i = 0; i < bits.length(); i += 6) {
            int value = Integer.parseInt(bits.substring(i, i + 6), 2);
            payload.append((char) (value < 40 ? value + 48 : value + 56));
        }
        String body = "AIVDM,1,1,,A," + payload + ",0";
        int checksum = 0;
        for (char c : body.toCharArray())
            checksum ^= c;
        return "!" + body + "*" + String.format("%02X", checksum);
    }

    private static void append(StringBuilder bits, long value, int width) {
        for (int i = width - 1; i >= 0; i--)
            bits.append((value >> i) & 1);
    }
}
