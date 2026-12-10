package dk.tbsalling.ais.tracker;

import java.time.Instant;

/**
 * Decides when a track has expired and is to be deleted from the {@link AISTracker}.
 * <p>
 * A policy is asked about one track at a time, and is given everything it needs to decide: it should keep no state
 * about the tracks it has seen. It can be called from several threads at once, and is called without the tracker
 * being locked, so it may take its time and may call the tracker.
 * <p>
 * If a policy throws, the failure is logged, the track in question is kept, and the other tracks are still judged.
 * <p>
 * This policy, for instance, expires vessels 10 minutes after their position was last heard, base stations after an
 * hour, and tracks which never had a position 30 minutes after their last update:
 * <pre>{@code
 * TrackExpiryPolicy policy = (track, heard, kind, now) -> {
 *     if (heard == null)
 *         return track.getTimeOfLastUpdate().isBefore(now.minus(Duration.ofMinutes(30)));
 *     Duration maxAge = kind == PositionReportKind.BASE_STATION ? Duration.ofHours(1) : Duration.ofMinutes(10);
 *     return heard.isBefore(now.minus(maxAge));
 * };
 * }</pre>
 */
@FunctionalInterface
public interface TrackExpiryPolicy {

    /**
     * @param track the track as it is known at the time of evaluation; an immutable snapshot.
     * @param timeOfLastUsablePosition when the last report with a usable position was heard; null for a track which
     *                                 never had one, such as a track known from static reports only. The same as
     *                                 {@link AISTrack#getTimeOfLastUsablePosition()}.
     * @param kindOfLastUsablePosition the kind of that report; null when {@code timeOfLastUsablePosition} is.
     * @param evaluationTime the time at which expiry is evaluated.
     * @return true if the track has expired and is to be deleted.
     */
    boolean isExpired(AISTrack track, Instant timeOfLastUsablePosition, PositionReportKind kindOfLastUsablePosition, Instant evaluationTime);
}
