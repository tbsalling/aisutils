package dk.tbsalling.ais.tracker;

import dk.tbsalling.ais.exporter.KMLExporter;
import dk.tbsalling.ais.filter.FilterFactory;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.nmea.NMEAMessageHandler;
import dk.tbsalling.aismessages.nmea.messages.NMEAMessage;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class ExistingAisRecordingTest {

    @Test
    void recordedMessagesAreTrackedFilteredAndExportedOffline() throws Exception {
        // Arrange
        List<AISMessage> messages = new ArrayList<>();
        NMEAMessageHandler decoder = new NMEAMessageHandler("sample-recording", messages::add);
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
            Objects.requireNonNull(getClass().getResourceAsStream("/ais-sample-1.nmea")),
            StandardCharsets.US_ASCII))) {
            input.lines().limit(4).forEach(line -> decoder.accept(new NMEAMessage(line)));
        }
        AISTracker sut = new AISTracker();
        Predicate<AISMessage> positionFilter = FilterFactory.newExpressionFilter("lat>40.0 and lng>1.0");
        Predicate<AISMessage> speedFilter = FilterFactory.newExpressionFilter("sog>1.0");

        // Act
        for (AISMessage message : messages)
            sut.update(message);
        long positioned = messages.stream().filter(positionFilter).count();
        long fast = messages.stream().filter(speedFilter).count();
        StringWriter kml = new StringWriter();
        KMLExporter.exportToKML(sut.getAisTracks(), kml);

        // Assert
        assertEquals(4, messages.size());
        assertEquals(4, sut.getNumberOfAisTracks());
        AISTrack precise = sut.getAisTrack(227006760);
        assertEquals(29685346 / 600000.0, precise.getLatitude(), 0.0);
        assertEquals(78828 / 600000.0, precise.getLongitude(), 0.0);
        assertEquals(2, positioned);
        assertEquals(1, fast);
        assertEquals(4, kml.toString().split("<Placemark>", -1).length - 1);
        assertTrue(kml.toString().contains("227006760"));
        sut.shutdown();
    }
}
