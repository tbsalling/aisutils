package dk.tbsalling.ais.tracker;

import com.google.common.collect.ImmutableSortedMap;
import com.google.common.collect.Maps;
import dk.tbsalling.aismessages.ais.messages.*;
import dk.tbsalling.aismessages.ais.messages.types.ShipType;
import dk.tbsalling.aismessages.ais.messages.types.TransponderClass;

import javax.annotation.concurrent.Immutable;
import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

import static java.util.Objects.requireNonNull;

/**
 * The AisTrack class contains the consolidated information known about a given target, normally as the result
 * of several received AIS messages.
 * <p>
 * A track is an immutable snapshot: every update of the tracker replaces the track with a new one.
 * <p>
 * A track keeps two kinds of time. The {@code getTimeOf...Update()} methods give the timestamps which the tracker
 * uses to order its updates. {@link #getTimeOfLastUsablePosition()} gives the time when the last report with a
 * usable position was heard, which is what position-based expiry is judged by.
 */
@Immutable
public final class AISTrack {

    AISTrack(StaticDataReport staticDataReport, Instant timeOfStaticUpdate) {
        requireNonNull(staticDataReport);
        requireNonNull(timeOfStaticUpdate);
        this(staticDataReport, null, null, null, null, timeOfStaticUpdate, null, null, null, null, PositionState.NONE);
    }

    AISTrack(DynamicDataReport dynamicDataReport, Instant timeOfDynamicUpdate) {
        this(dynamicDataReport, timeOfDynamicUpdate, timeOfDynamicUpdate);
    }

    /**
     * @param timeOfDynamicUpdate the timestamp ordering this update.
     * @param timeHeardByReceiver the time when the report was heard.
     */
    AISTrack(DynamicDataReport dynamicDataReport, Instant timeOfDynamicUpdate, Instant timeHeardByReceiver) {
        requireNonNull(dynamicDataReport);
        requireNonNull(timeOfDynamicUpdate);
        requireNonNull(timeHeardByReceiver);
        this(null, dynamicDataReport, null, null, null, null, timeOfDynamicUpdate, null, null, null,
                PositionState.NONE.after(PositionReportKind.DYNAMIC, dynamicDataReport.getLatitude(), dynamicDataReport.getLongitude(), timeHeardByReceiver));
    }

    AISTrack(AidToNavigationReport aidToNavigationReport, Instant timeOfAtonUpdate) {
        this(aidToNavigationReport, timeOfAtonUpdate, timeOfAtonUpdate);
    }

    /**
     * @param timeOfAtonUpdate the timestamp ordering this update.
     * @param timeHeardByReceiver the time when the report was heard.
     */
    AISTrack(AidToNavigationReport aidToNavigationReport, Instant timeOfAtonUpdate, Instant timeHeardByReceiver) {
        requireNonNull(aidToNavigationReport);
        requireNonNull(timeOfAtonUpdate);
        requireNonNull(timeHeardByReceiver);
        this(null, null, aidToNavigationReport, null, null, null, null, timeOfAtonUpdate, null, null,
                PositionState.NONE.after(PositionReportKind.AID_TO_NAVIGATION, aidToNavigationReport.getLatitude(), aidToNavigationReport.getLongitude(), timeHeardByReceiver));
    }

    /**
     * @param timeOfBaseStationUpdate the timestamp ordering this update.
     * @param timeHeardByReceiver the time when the report was heard.
     */
    AISTrack(BaseStationReport baseStationReport, Instant timeOfBaseStationUpdate, Instant timeHeardByReceiver) {
        requireNonNull(baseStationReport);
        requireNonNull(timeOfBaseStationUpdate);
        requireNonNull(timeHeardByReceiver);
        this(null, null, null, baseStationReport, null, null, null, null, timeOfBaseStationUpdate, null,
                PositionState.NONE.after(PositionReportKind.BASE_STATION, baseStationReport.getLatitude(), baseStationReport.getLongitude(), timeHeardByReceiver));
    }

    AISTrack(StaticDataReport staticDataReport, DynamicDataReport dynamicDataReport, Instant timeOfStaticUpdate, Instant timeOfDynamicUpdate) {
        this(staticDataReport, dynamicDataReport, null, null, null, timeOfStaticUpdate, timeOfDynamicUpdate, null, null, null,
                positionStateAfter(PositionState.NONE, dynamicDataReport, timeOfDynamicUpdate));
    }

    /**
     * Create a new AisTrack using another track to build history.
     */
    AISTrack(AISTrack oldTrack, StaticDataReport staticDataReport, Instant timeOfStaticUpdate) {
        requireNonNull(staticDataReport);
        requireNonNull(timeOfStaticUpdate);
        this(staticDataReport, oldTrack.dynamicDataReport, oldTrack.aidToNavigationReport, oldTrack.baseStationReport,
                complementaryStaticData(oldTrack, staticDataReport),
                timeOfStaticUpdate, oldTrack.timeOfDynamicUpdate, oldTrack.timeOfAtonUpdate, oldTrack.timeOfBaseStationUpdate,
                oldTrack.dynamicDataHistory, oldTrack.positionState);
    }

    /**
     * Create a new AisTrack using another track to build history.
     */
    AISTrack(AISTrack oldTrack, DynamicDataReport dynamicDataReport, Instant timeOfDynamicUpdate) {
        requireNonNull(dynamicDataReport);
        requireNonNull(timeOfDynamicUpdate);
        this(oldTrack.staticDataReport, dynamicDataReport, oldTrack.aidToNavigationReport, oldTrack.baseStationReport,
                oldTrack.staticDataFallback,
                oldTrack.timeOfStaticUpdate, timeOfDynamicUpdate, oldTrack.timeOfAtonUpdate, oldTrack.timeOfBaseStationUpdate,
                copyDynamicHistory(oldTrack),
                oldTrack.positionState.after(PositionReportKind.DYNAMIC, dynamicDataReport.getLatitude(), dynamicDataReport.getLongitude(), timeOfDynamicUpdate));
    }

    /**
     * Create a new AisTrack using another track to build history.
     */
    AISTrack(AISTrack oldTrack, StaticDataReport staticDataReport, DynamicDataReport dynamicDataReport, Instant timeOfStaticUpdate, Instant timeOfDynamicUpdate) {
        this(staticDataReport, dynamicDataReport, oldTrack.aidToNavigationReport, oldTrack.baseStationReport,
                complementaryStaticData(oldTrack, staticDataReport),
                timeOfStaticUpdate, timeOfDynamicUpdate, oldTrack.timeOfAtonUpdate, oldTrack.timeOfBaseStationUpdate,
                copyDynamicHistory(oldTrack),
                positionStateAfter(oldTrack.positionState, dynamicDataReport, timeOfDynamicUpdate));
    }

    /**
     * @param timeOfDynamicUpdate the timestamp ordering this update.
     * @param timeHeardByReceiver the time when the report was heard.
     * @return a new track with a newer dynamic report. The previous one moves to the history; everything else is kept.
     */
    AISTrack updatedWith(DynamicDataReport dynamicDataReport, Instant timeOfDynamicUpdate, Instant timeHeardByReceiver) {
        requireNonNull(dynamicDataReport);
        requireNonNull(timeOfDynamicUpdate);
        requireNonNull(timeHeardByReceiver);
        return new AISTrack(staticDataReport, dynamicDataReport, aidToNavigationReport, baseStationReport,
                staticDataFallback,
                timeOfStaticUpdate, timeOfDynamicUpdate, timeOfAtonUpdate, timeOfBaseStationUpdate,
                copyDynamicHistory(this),
                positionState.after(PositionReportKind.DYNAMIC, dynamicDataReport.getLatitude(), dynamicDataReport.getLongitude(), timeHeardByReceiver));
    }

    /**
     * @param timeOfAtonUpdate the timestamp ordering this update.
     * @param timeHeardByReceiver the time when the report was heard.
     * @return a new track with a newer aid-to-navigation report. Everything else is kept.
     */
    AISTrack updatedWith(AidToNavigationReport aidToNavigationReport, Instant timeOfAtonUpdate, Instant timeHeardByReceiver) {
        requireNonNull(aidToNavigationReport);
        requireNonNull(timeOfAtonUpdate);
        requireNonNull(timeHeardByReceiver);
        return new AISTrack(staticDataReport, dynamicDataReport, aidToNavigationReport, baseStationReport,
                staticDataFallback,
                timeOfStaticUpdate, timeOfDynamicUpdate, timeOfAtonUpdate, timeOfBaseStationUpdate,
                dynamicDataHistory,
                positionState.after(PositionReportKind.AID_TO_NAVIGATION, aidToNavigationReport.getLatitude(), aidToNavigationReport.getLongitude(), timeHeardByReceiver));
    }

    /**
     * @param timeOfBaseStationUpdate the timestamp ordering this update.
     * @param timeHeardByReceiver the time when the report was heard.
     * @return a new track with a newer base station report. Everything else is kept.
     */
    AISTrack updatedWith(BaseStationReport baseStationReport, Instant timeOfBaseStationUpdate, Instant timeHeardByReceiver) {
        requireNonNull(baseStationReport);
        requireNonNull(timeOfBaseStationUpdate);
        requireNonNull(timeHeardByReceiver);
        return new AISTrack(staticDataReport, dynamicDataReport, aidToNavigationReport, baseStationReport,
                staticDataFallback,
                timeOfStaticUpdate, timeOfDynamicUpdate, timeOfAtonUpdate, timeOfBaseStationUpdate,
                dynamicDataHistory,
                positionState.after(PositionReportKind.BASE_STATION, baseStationReport.getLatitude(), baseStationReport.getLongitude(), timeHeardByReceiver));
    }

    /**
     * Copy constructor which prunes the dynamic history.
     *
     * @param originalTrack the track to copy.
     * @param pruneInstantPredicate history entries whose timestamp satisfies this predicate are dropped.
     */
    AISTrack(AISTrack originalTrack, Predicate<Instant> pruneInstantPredicate) {
        this.staticDataReport = originalTrack.staticDataReport;
        this.dynamicDataReport = originalTrack.dynamicDataReport;
        this.aidToNavigationReport = originalTrack.aidToNavigationReport;
        this.baseStationReport = originalTrack.baseStationReport;
        this.staticDataFallback = originalTrack.staticDataFallback;

        if (originalTrack.dynamicDataHistory == null) {
            this.dynamicDataHistory = null;
        } else {
            TreeMap<Instant, DynamicDataReport> kept = new TreeMap<>();
            originalTrack.dynamicDataHistory.forEach((instant, report) -> {
                if (!pruneInstantPredicate.test(instant))
                    kept.put(instant, report);
            });
            this.dynamicDataHistory = ImmutableSortedMap.copyOfSorted(kept);
        }

        this.timeOfStaticUpdate = originalTrack.timeOfStaticUpdate;
        this.timeOfDynamicUpdate = originalTrack.timeOfDynamicUpdate;
        this.timeOfAtonUpdate = originalTrack.timeOfAtonUpdate;
        this.timeOfBaseStationUpdate = originalTrack.timeOfBaseStationUpdate;
        this.positionState = originalTrack.positionState;
    }

    private AISTrack(StaticDataReport staticDataReport, DynamicDataReport dynamicDataReport, AidToNavigationReport aidToNavigationReport, BaseStationReport baseStationReport,
                     StaticDataReport staticDataFallback,
                     Instant timeOfStaticUpdate, Instant timeOfDynamicUpdate, Instant timeOfAtonUpdate, Instant timeOfBaseStationUpdate,
                     ImmutableSortedMap<Instant, DynamicDataReport> dynamicDataHistory, PositionState positionState) {
        this.staticDataReport = staticDataReport;
        this.dynamicDataReport = dynamicDataReport;
        this.aidToNavigationReport = aidToNavigationReport;
        this.baseStationReport = baseStationReport;
        this.staticDataFallback = staticDataFallback;
        this.timeOfStaticUpdate = timeOfStaticUpdate;
        this.timeOfDynamicUpdate = timeOfDynamicUpdate;
        this.timeOfAtonUpdate = timeOfAtonUpdate;
        this.timeOfBaseStationUpdate = timeOfBaseStationUpdate;
        this.dynamicDataHistory = dynamicDataHistory;
        this.positionState = positionState;

        validateState();
    }

    /**
     * Which report the position is read from, and when a usable position was last heard.
     *
     * @param latestKind the kind of the latest accepted report carrying a position, usable or not.
     * @param timeOfLastUsablePosition when the latest accepted report with a usable position was heard.
     * @param kindOfLastUsablePosition the kind of that report.
     */
    private record PositionState(PositionReportKind latestKind, Instant timeOfLastUsablePosition, PositionReportKind kindOfLastUsablePosition) {

        static final PositionState NONE = new PositionState(null, null, null);

        /** The state after a report of the given kind is accepted. An unusable position keeps what was known. */
        PositionState after(PositionReportKind kind, double latitude, double longitude, Instant timeHeardByReceiver) {
            return isUsablePosition(latitude, longitude)
                    ? new PositionState(kind, timeHeardByReceiver, kind)
                    : new PositionState(kind, timeOfLastUsablePosition, kindOfLastUsablePosition);
        }
    }

    /** The state after the dynamic report of a track is replaced by the given one, which may be null. */
    private static PositionState positionStateAfter(PositionState before, DynamicDataReport dynamicDataReport, Instant timeHeardByReceiver) {
        PositionState after;
        if (dynamicDataReport != null && timeHeardByReceiver != null)
            after = before.after(PositionReportKind.DYNAMIC, dynamicDataReport.getLatitude(), dynamicDataReport.getLongitude(), timeHeardByReceiver);
        else if (before.latestKind() == PositionReportKind.DYNAMIC || before.kindOfLastUsablePosition() == PositionReportKind.DYNAMIC)
            after = PositionState.NONE; // The position came from a dynamic report which the track no longer holds
        else
            after = before;
        return after;
    }

    /** A position is usable when both coordinates are available and within range; 0 is a valid coordinate. */
    private static boolean isUsablePosition(double latitude, double longitude) {
        return latitude >= -90.0 && latitude <= 90.0 && longitude >= -180.0 && longitude <= 180.0;
    }

    /**
     * Message 24 is sent in two parts: Part A carries the name, Part B the call sign, ship type and dimensions.
     * When the new static report is one part, find the most recent report of the other part, so that the track
     * can answer for both.
     *
     * @return the report to fall back on for fields the new report does not carry, or null if there is none.
     */
    private static StaticDataReport complementaryStaticData(AISTrack oldTrack, StaticDataReport newReport) {
        if (!(newReport instanceof ClassBCSStaticDataReport newPart))
            return null;
        if (oldTrack.staticDataReport instanceof ClassBCSStaticDataReport oldPart)
            return oldPart.getPart() != newPart.getPart() ? oldPart : oldTrack.staticDataFallback;
        return null;
    }

    private static ImmutableSortedMap<Instant, DynamicDataReport> copyDynamicHistory(AISTrack oldTrack) {
        ImmutableSortedMap<Instant, DynamicDataReport> dynamicHistory = null;

        if (oldTrack.timeOfDynamicUpdate != null && oldTrack.dynamicDataReport != null) {
            // Two reports can carry the same timestamp; the later one then replaces the earlier in the history.
            TreeMap<Instant, DynamicDataReport> entries = oldTrack.dynamicDataHistory == null ? new TreeMap<>() : new TreeMap<>(oldTrack.dynamicDataHistory);
            entries.put(oldTrack.timeOfDynamicUpdate, oldTrack.dynamicDataReport);
            dynamicHistory = ImmutableSortedMap.copyOfSorted(entries);
        } else {
            dynamicHistory = oldTrack.dynamicDataHistory;
        }

        return dynamicHistory;
    }

    private void validateState() {
        if (staticDataReport == null && dynamicDataReport == null && aidToNavigationReport == null && baseStationReport == null)
            throw new IllegalArgumentException("A StaticDataReport or BasicDynamicDataReport or AidToNavigationReport or BaseStationReport must be provided");
        if (staticDataReport != null && timeOfStaticUpdate == null)
            throw new IllegalArgumentException("timeOfStaticUpdate cannot be null when staticDataReport is not");
        if (dynamicDataReport != null && timeOfDynamicUpdate == null)
            throw new IllegalArgumentException("timeOfDynamicUpdate cannot be null when dynamicDataReport is not");
        if (aidToNavigationReport != null && timeOfAtonUpdate == null)
            throw new IllegalArgumentException("timeOfAtonUpdate cannot be null when aidToNavigationReport is not");
        if (baseStationReport != null && timeOfBaseStationUpdate == null)
            throw new IllegalArgumentException("timeOfBaseStationUpdate cannot be null when baseStationReport is not");
        if (timeOfStaticUpdate != null && staticDataReport == null)
            throw new IllegalArgumentException("timeOfStaticUpdate cannot be provided when staticDataReport is not");
        if (timeOfDynamicUpdate != null && dynamicDataReport == null)
            throw new IllegalArgumentException("timeOfDynamicUpdate cannot be provided when dynamicDataReport is not");
        if (timeOfAtonUpdate != null && aidToNavigationReport == null)
            throw new IllegalArgumentException("timeOfAtonUpdate cannot be provided when aidToNavigationReport is not");
        if (timeOfBaseStationUpdate != null && baseStationReport == null)
            throw new IllegalArgumentException("timeOfBaseStationUpdate cannot be provided when baseStationReport is not");
        // The static and the dynamic report may come from different transponder classes: on live data a vessel is
        // often heard with, say, Class A position reports and a Class B static report. Both are kept.
        if (staticDataReport != null && dynamicDataReport != null && mmsiOf(staticDataReport) != mmsiOf(dynamicDataReport))
            throw new IllegalArgumentException("Provided constructor arguments must have same MMSI, not " + mmsiOf(staticDataReport) + " and " + mmsiOf(dynamicDataReport));
        if (getMmsi() <= 0) // TODO http://en.wikipedia.org/wiki/Maritime_Mobile_Service_Identity
            throw new IllegalArgumentException("MMSI " + getMmsi() + " is invalid.");
    }

    private static long mmsiOf(Object report) {
        return ((AISMessage) report).getSourceMmsi().getMmsi();
    }

    @Override
    public String toString() {
        return "AisTrack{" +
                "mmsi=" + getMmsi() +
                ", transponderClass=" + getTransponderClass() +
                ", callsign='" + getCallsign() + '\'' +
                ", shipName='" + getShipName() + '\'' +
                ", shipType=" + getShipType() +
                ", toBow=" + getToBow() +
                ", toStern=" + getToStern() +
                ", toStarboard=" + getToStarboard() +
                ", toPort=" + getToPort() +
                ", latitude=" + getLatitude() +
                ", longitude=" + getLongitude() +
                ", speedOverGround=" + getSpeedOverGround() +
                ", courseOverGround=" + getCourseOverGround() +
                ", trueHeading=" + getTrueHeading() +
                ", second=" + getSecond() +
                '}';
    }

    @Override
    public int hashCode() {
        int result = staticDataReport != null ? staticDataReport.hashCode() : 0;
        result = 31*result + (dynamicDataReport != null ? dynamicDataReport.hashCode() : 0);
        result = 31*result + (aidToNavigationReport != null ? aidToNavigationReport.hashCode() : 0);
        result = 31*result + (timeOfStaticUpdate != null ? timeOfStaticUpdate.hashCode() : 0);
        result = 31*result + (timeOfDynamicUpdate != null ? timeOfDynamicUpdate.hashCode() : 0);
        result = 31*result + (baseStationReport != null ? baseStationReport.hashCode() : 0);
        return result;
    }

    public long getMmsi() {
        return mmsiOf(dynamicDataReport != null ? dynamicDataReport :
                staticDataReport != null ? staticDataReport :
                        aidToNavigationReport != null ? aidToNavigationReport : baseStationReport);
    }

    /**
     * @return the transponder class of the latest dynamic report, or of the static report if no position is known.
     * A vessel can be heard with reports of both classes; the one its positions come from is given here.
     */
    public TransponderClass getTransponderClass() {
        return dynamicDataReport != null ? dynamicDataReport.getTransponderClass() : staticDataReport != null ? staticDataReport.getTransponderClass() : null;
    }

    /**
     * @return the latest of the timestamps ordering the updates of this track.
     */
    public Instant getTimeOfLastUpdate() {
        return Stream.of(timeOfStaticUpdate, timeOfDynamicUpdate, timeOfAtonUpdate, timeOfBaseStationUpdate)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    public Instant getTimeOfStaticUpdate() {
        return timeOfStaticUpdate;
    }

    public Instant getTimeOfDynamicUpdate() {
        return timeOfDynamicUpdate;
    }

    public Instant getTimeOfAtonUpdate() {
        return timeOfAtonUpdate;
    }

    /**
     * @return the timestamp ordering the latest base station report, or null if no such report is known.
     */
    public Instant getTimeOfBaseStationUpdate() {
        return timeOfBaseStationUpdate;
    }

    /**
     * The time when the latest accepted report with a usable position was heard: the explicit heard time passed to
     * {@link AISTracker#update(AISMessage, Instant, Instant)}, or otherwise the reception time in the metadata
     * of the AIS message if there is one, falling back to the timestamp given to the tracker with the message.
     * <p>
     * A position is usable when both latitude and longitude are available. Static reports, and reports whose
     * position is not available, leave this time unchanged; so it can be earlier than the report which
     * {@link #getLatitude()} and {@link #getLongitude()} currently answer from. It is not used to order updates, and
     * can be earlier than that of a previous track snapshot if reports are heard out of order.
     *
     * @return the time, or null if no usable position has been heard.
     */
    public Instant getTimeOfLastUsablePosition() {
        return positionState.timeOfLastUsablePosition();
    }

    /**
     * @return the kind of the report behind {@link #getTimeOfLastUsablePosition()}, or null if no usable position
     * has been heard.
     */
    public PositionReportKind getKindOfLastUsablePosition() {
        return positionState.kindOfLastUsablePosition();
    }

    /**
     * @return the kind of the latest accepted report carrying a position, which {@link #getLatitude()} and
     * {@link #getLongitude()} answer from; null if the track has no such report.
     */
    public PositionReportKind getKindOfLatestPositionReport() {
        return positionState.latestKind();
    }

    public StaticDataReport getStaticDataReport() {
        return staticDataReport;
    }

    public DynamicDataReport getDynamicDataReport() {
        return dynamicDataReport;
    }

    public AidToNavigationReport getAidToNavigationReport() {
        return aidToNavigationReport;
    }

    /**
     * @return the latest base station report, or null if no such report is known.
     */
    public BaseStationReport getBaseStationReport() {
        return baseStationReport;
    }

    public String getCallsign() {
        String callsign = staticDataReport != null ? staticDataReport.getCallsign() : null;
        return callsign == null && staticDataFallback != null ? staticDataFallback.getCallsign() : callsign;
    }

    public String getShipName() {
        String shipName = staticDataReport != null ? staticDataReport.getShipName() : null;
        return shipName == null && staticDataFallback != null ? staticDataFallback.getShipName() : shipName;
    }

    public ShipType getShipType()  {
        ShipType shipType = staticDataReport != null ? staticDataReport.getShipType() : null;
        return shipType == null && staticDataFallback != null ? staticDataFallback.getShipType() : shipType;
    }

    public Integer getToBow()  {
        if (staticDataReport != null)
            return dimension(staticDataReport.getToBow(), StaticDataReport::getToBow);
        // Written out, as a conditional expression mixing int and null would unbox the null
        return aidToNavigationReport != null ? Integer.valueOf(aidToNavigationReport.getToBow()) : null;
    }

    public Integer getToStern()  {
        if (staticDataReport != null)
            return dimension(staticDataReport.getToStern(), StaticDataReport::getToStern);
        // Written out, as a conditional expression mixing int and null would unbox the null
        return aidToNavigationReport != null ? Integer.valueOf(aidToNavigationReport.getToStern()) : null;
    }

    public Integer getToStarboard()  {
        if (staticDataReport != null)
            return dimension(staticDataReport.getToStarboard(), StaticDataReport::getToStarboard);
        // Written out, as a conditional expression mixing int and null would unbox the null
        return aidToNavigationReport != null ? Integer.valueOf(aidToNavigationReport.getToStarboard()) : null;
    }

    public Integer getToPort()  {
        if (staticDataReport != null)
            return dimension(staticDataReport.getToPort(), StaticDataReport::getToPort);
        // Written out, as a conditional expression mixing int and null would unbox the null
        return aidToNavigationReport != null ? Integer.valueOf(aidToNavigationReport.getToPort()) : null;
    }

    /** A dimension of 0 means "not available"; the other part of a Message 24 pair may then know it. */
    private int dimension(int value, ToIntFunction<StaticDataReport> getter) {
        return value == 0 && staticDataFallback != null ? getter.applyAsInt(staticDataFallback) : value;
    }

    /**
     * @return latitude in degrees of the latest accepted report carrying a position, or null if unavailable
     */
    public Double getLatitude()  {
        Double latitude = null;
        if (positionState.latestKind() != null) {
            latitude = availableCoordinate(switch (positionState.latestKind()) {
                case DYNAMIC -> dynamicDataReport.getLatitude();
                case AID_TO_NAVIGATION -> aidToNavigationReport.getLatitude();
                case BASE_STATION -> baseStationReport.getLatitude();
            });
        }
        return latitude;
    }

    /**
     * @return longitude in degrees of the latest accepted report carrying a position, or null if unavailable
     */
    public Double getLongitude()  {
        Double longitude = null;
        if (positionState.latestKind() != null) {
            longitude = availableCoordinate(switch (positionState.latestKind()) {
                case DYNAMIC -> dynamicDataReport.getLongitude();
                case AID_TO_NAVIGATION -> aidToNavigationReport.getLongitude();
                case BASE_STATION -> baseStationReport.getLongitude();
            });
        }
        return longitude;
    }

    private Double availableCoordinate(double value) {
        return Double.isNaN(value) ? null : value;
    }

    /**
     * @return speed over ground in knots, or null if unavailable
     */
    public Float getSpeedOverGround()  {
        if (dynamicDataReport != null) {
            float value = dynamicDataReport.getSpeedOverGround();
            return Float.isNaN(value) ? null : value;
        } else {
            return null;
        }
    }

    /**
     * @return course over ground in degrees, or null if unavailable
     */
    public Float getCourseOverGround()  {
        if (dynamicDataReport != null) {
            float value = dynamicDataReport.getCourseOverGround();
            return Float.isNaN(value) ? null : value;
        } else {
            return null;
        }
    }

    public Integer getTrueHeading()  {
        return dynamicDataReport instanceof ExtendedDynamicDataReport ? ((ExtendedDynamicDataReport) dynamicDataReport).getTrueHeading() : null;
    }

    public Integer getSecond()  {
        return dynamicDataReport instanceof ExtendedDynamicDataReport ? ((ExtendedDynamicDataReport) dynamicDataReport).getSecond() :
                aidToNavigationReport != null ? aidToNavigationReport.getSecond() : null;
    }

    /* Return an immutable and sorted map of this track's dynamic history. */
    public ImmutableSortedMap<Instant, DynamicDataReport> getDynamicDataHistory() {
        return dynamicDataHistory == null ? ImmutableSortedMap.copyOf(Maps.newTreeMap()) : dynamicDataHistory;
    }

    private final StaticDataReport staticDataReport;
    private final DynamicDataReport dynamicDataReport;
    private final AidToNavigationReport aidToNavigationReport;
    private final BaseStationReport baseStationReport;

    /* The other part of a Message 24 pair, when staticDataReport is one part; otherwise null. */
    private final StaticDataReport staticDataFallback;

    private final Instant timeOfStaticUpdate;
    private final Instant timeOfDynamicUpdate;
    private final Instant timeOfAtonUpdate;
    private final Instant timeOfBaseStationUpdate;

    private final PositionState positionState;

    /* Dynamic history of the track excluding the most recent, current value */
    private final ImmutableSortedMap<Instant, DynamicDataReport> dynamicDataHistory;
}
