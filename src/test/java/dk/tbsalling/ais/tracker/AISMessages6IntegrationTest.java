package dk.tbsalling.ais.tracker;

import dk.tbsalling.ais.exporter.KMLExporter;
import dk.tbsalling.ais.filter.FilterFactory;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.nmea.NMEAMessageHandler;
import dk.tbsalling.aismessages.nmea.messages.NMEAMessage;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class AISMessages6IntegrationTest {

    private static final String MISSING = "!AIVDM,1,1,,A,15NOpt0P?w<tSF0l4Q@>4?wp0000,0*19";
    private static final String PRECISE = "!AIVDM,1,1,,A,15NOpt0P1s1N<:LOjPDllgwp0000,0*61";
    private static final String ZERO = "!AIVDM,1,1,,A,15NOpt0P0000000000000?wp0000,0*4F";
    private static final String STATIC_1 = "!AIVDM,2,1,6,B,55NOpt400001L@O?;G0HuE9@R15D59@E:222220O0p>4440Ht6hhjH4QDiDU,0*46";
    private static final String STATIC_2 = "!AIVDM,2,2,6,B,QH888888880,2*38";

    private AISMessage parse(String... sentences) {
        List<AISMessage> messages = new ArrayList<>();
        NMEAMessageHandler handler = new NMEAMessageHandler("test", messages::add);
        for (String sentence : sentences)
            handler.accept(new NMEAMessage(sentence));
        assertEquals(1, messages.size());
        return messages.get(0);
    }

    @Test
    void trackExposesUnavailableReadingsAsNull() {
        // Arrange
        AISTracker sut = new AISTracker();

        // Act
        sut.update(parse(MISSING));
        AISTrack track = sut.getAisTrack(367524080);

        // Assert
        assertNull(track.getLatitude());
        assertNull(track.getLongitude());
        assertNull(track.getSpeedOverGround());
        assertNull(track.getCourseOverGround());
        assertNull(track.getTrueHeading());
        assertNull(track.getSecond());
        sut.shutdown();
    }

    @Test
    void trackRetainsDoublePrecisionAndKmlUsesDecimalPoints() throws Exception {
        // Arrange
        AISTracker sut = new AISTracker();
        sut.update(parse(PRECISE));
        AISTrack track = sut.getAisTrack(367524080);
        StringWriter writer = new StringWriter();
        Locale previous = Locale.getDefault();

        // Act
        try {
            Locale.setDefault(Locale.GERMANY);
            KMLExporter.exportSingleTrackToKML(track, writer);
        } finally {
            Locale.setDefault(previous);
            sut.shutdown();
        }

        // Assert
        assertEquals(33333331 / 600000.0, track.getLatitude(), 0.0);
        assertEquals(12345678 / 600000.0, track.getLongitude(), 0.0);
        assertTrue(writer.toString().contains("<coordinates>20.576130,55.555552,0</coordinates>"));
    }

    @Test
    void kmlRejectsAndSkipsMissingPositions() throws Exception {
        // Arrange
        AISTracker tracker = new AISTracker();
        tracker.update(parse(MISSING));
        AISTrack track = tracker.getAisTrack(367524080);
        StringWriter sut = new StringWriter();

        // Act
        KMLExporter.exportToKML(List.of(track), sut);

        // Assert
        assertFalse(sut.toString().contains("<Placemark>"));
        assertThrows(IllegalArgumentException.class, () -> KMLExporter.exportSingleTrackToKML(track, new StringWriter()));
        tracker.shutdown();
    }

    @Test
    void missingReadingsNeverMatchNumericComparisons() {
        // Arrange
        AISMessage message = parse(MISSING);
        AISMessage staticMessage = parse(STATIC_1, STATIC_2);
        List<String> expressions = new ArrayList<>();
        for (String field : List.of("lat", "lng", "sog", "cog")) {
            for (String operator : List.of("=", "!=", "<", "<=", ">", ">=")) {
                expressions.add(field + operator + "0.0");
                if (field.equals("sog") || field.equals("cog"))
                    expressions.add(field + operator + "0");
            }
        }

        // Act and Assert
        for (String expression : expressions) {
            Predicate<AISMessage> sut = FilterFactory.newExpressionFilter(expression);
            assertFalse(sut.test(message), expression + " dynamic");
            assertFalse(sut.test(staticMessage), expression + " static after unavailable dynamic");
            assertFalse(FilterFactory.newExpressionFilter(expression).test(staticMessage), expression + " static only");
        }
    }

    @Test
    void zeroReadingsAreNotTreatedAsMissing() {
        // Arrange
        AISMessage message = parse(ZERO);
        List<String> expressions = List.of("lat=0.0", "lng=0.0", "sog=0", "sog=0.0", "cog=0", "cog=0.0");

        // Act and Assert
        for (String expression : expressions) {
            Predicate<AISMessage> sut = FilterFactory.newExpressionFilter(expression);
            assertTrue(sut.test(message), expression);
        }
    }

    @Test
    void availableReadingsMatchForDynamicAndFollowingStaticMessages() {
        // Arrange
        AISMessage dynamic = parse(PRECISE);
        AISMessage staticMessage = parse(STATIC_1, STATIC_2);
        List<String> expressions = List.of("lat>55.55555", "lng<20.57614", "sog=12", "sog>12.2", "cog=123", "cog>123.3");

        // Act and Assert
        for (String expression : expressions) {
            Predicate<AISMessage> sut = FilterFactory.newExpressionFilter(expression);
            assertTrue(sut.test(dynamic), expression + " dynamic");
            assertTrue(sut.test(staticMessage), expression + " static");
        }
    }
}
