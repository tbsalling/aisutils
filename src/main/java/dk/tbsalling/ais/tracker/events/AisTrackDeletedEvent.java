package dk.tbsalling.ais.tracker.events;

import dk.tbsalling.ais.tracker.AISTrack;

import javax.annotation.concurrent.Immutable;
import java.util.UUID;

/**
 * This event is fired whenever an AisTrack is deleted by the tracker. It carries the track as it was when it was
 * deleted.
 * <p>
 * Every deletion is one event with its own id. A vessel heard again after its track was deleted gets a new track,
 * whose later deletion is another event with another id.
 */
@Immutable
public final class AisTrackDeletedEvent extends AisTrackEvent {

    public AisTrackDeletedEvent(AISTrack aisTrack) {
        super(aisTrack);
        this.eventId = UUID.randomUUID();
    }

    /**
     * @return the id of this deletion, unique to this event.
     */
    public UUID getEventId() {
        return eventId;
    }

    @Override
    public String toString() {
        return "AisTrackDeletedEvent{eventId=" + eventId + "} " + super.toString();
    }

    private final UUID eventId;
}
