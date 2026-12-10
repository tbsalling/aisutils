package dk.tbsalling.ais.tracker;

import com.google.common.eventbus.Subscribe;
import com.google.common.util.concurrent.MoreExecutors;
import dk.tbsalling.ais.tracker.events.*;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.nmea.NMEAMessageHandler;
import dk.tbsalling.aismessages.nmea.exceptions.InvalidMessage;
import dk.tbsalling.aismessages.nmea.messages.NMEAMessage;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

public class AISTrackerEventsTest {

    @Test
    public void testEvents() throws Exception {
        // Base stations in the recording are tracked by default
        assertEvents(new AISTracker(), 971, 7, 6, 846, 125);
    }

    @Test
    public void testEventsWithoutBaseStations() throws Exception {
        assertEvents(new AISTracker(AISTrackerOptions.defaults().withBaseStationsTracked(false)), 939, 7, 6, 816, 123);
    }

    private void assertEvents(AISTracker aisTracker, int numCreated, int numUpdated, int numDynamicsUpdated, int numDeleted, int numTracks) throws Exception {
        final AtomicInteger numWallclockEvents = new AtomicInteger();
        final AtomicInteger numCreateEvents = new AtomicInteger();
        final AtomicInteger numUpdateEvents = new AtomicInteger();
        final AtomicInteger numDynamicUpdateEvents = new AtomicInteger();
        final AtomicInteger numDeleteEvents = new AtomicInteger();

        aisTracker.setStalePeriod(Duration.ofMinutes(10));
        aisTracker.setStaleCheckPeriod(Duration.ofMinutes(1));
        aisTracker.setTaskExecutor(MoreExecutors.newDirectExecutorService());
        InputStream inputStream = Thread.currentThread().getContextClassLoader().getResource("ais-sample-1.nmea").openStream();

        aisTracker.registerSubscriber(new Object() {
            @Subscribe
            public void wallclockChanged(WallclockChangedEvent event) {
                numWallclockEvents.incrementAndGet();
            }

            @Subscribe
            public void aisTrackCreated(AisTrackCreatedEvent event) {
                numCreateEvents.incrementAndGet();
                assertNotNull(event.getAisTrack());
                assertTrue(event.getMmsi() > 0);
                assertEquals(event.getMmsi(), event.getAisTrack().getMmsi());
            }

            @Subscribe
            public void aisTrackUpdated(AisTrackUpdatedEvent event) {
                numUpdateEvents.incrementAndGet();
                assertNotNull(event.getAisTrack());
                assertTrue(event.getMmsi() > 0);
                assertEquals(event.getMmsi(), event.getAisTrack().getMmsi());
            }

            @Subscribe
            public void aisTrackDynamicsUpdated(AisTrackDynamicsUpdatedEvent event) {
                numDynamicUpdateEvents.incrementAndGet();
                assertNotNull(event.getAisTrack());
                assertTrue(event.getMmsi() > 0);
                assertEquals(event.getMmsi(), event.getAisTrack().getMmsi());
            }

            @Subscribe
            public void aisTrackDeleted(AisTrackDeletedEvent event) {
                numDeleteEvents.incrementAndGet();
                assertNotNull(event.getAisTrack());
                assertTrue(event.getMmsi() > 0);
                assertEquals(event.getMmsi(), event.getAisTrack().getMmsi());
            }
        });

        final Instant wallclockStart = Instant.parse("2015-02-02T00:00:00.000Z");

        final Instant[] wallclock = {wallclockStart};
        processAISInputStream(inputStream, msg -> {
            try {
                aisTracker.update(msg, wallclock[0]);
                wallclock[0] = wallclock[0].plusSeconds(5);
            } catch (IllegalArgumentException ignored) {
            }
        });
        aisTracker.shutdown();

        assertTrue(aisTracker.isShutdown());
        assertEquals(1001, numWallclockEvents.get());
        assertEquals(numCreated, numCreateEvents.get());
        assertEquals(numUpdated, numUpdateEvents.get());
        assertEquals(numDynamicsUpdated, numDynamicUpdateEvents.get());
        assertEquals(numDeleted, numDeleteEvents.get());
        assertEquals(numTracks, aisTracker.getNumberOfAisTracks());
    }

    private void processAISInputStream(InputStream inputStream, Consumer<AISMessage> doSomething) throws Exception {
        BufferedReader input = new BufferedReader(new InputStreamReader(inputStream));

        NMEAMessageHandler nmeaMessageHandler = new NMEAMessageHandler("TESTSRC1", new Consumer<AISMessage>() {
            @Override
            public void accept(AISMessage aisMessage) {
                doSomething.accept(aisMessage);
            }
        });

        int numLines = 0;
        String line;
        while((line = input.readLine()) != null) {
            try {
                nmeaMessageHandler.accept(new NMEAMessage(line));
                numLines++;
            } catch(InvalidMessage ignored) {
            }
        }

        assertEquals(1018, numLines);
    }

}
