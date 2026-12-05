package dk.tbsalling.ais.tracker;

import com.google.common.collect.ImmutableSortedMap;
import com.google.common.collect.Maps;
import dk.tbsalling.aismessages.ais.messages.*;
import dk.tbsalling.aismessages.ais.messages.types.ShipType;
import dk.tbsalling.aismessages.ais.messages.types.TransponderClass;

import javax.annotation.concurrent.Immutable;
import java.time.Instant;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import static java.util.Objects.requireNonNull;

/**
 * The AisTrack class contains the consolidated information known about a given target, normally as the result
 * of several received AIS messages.
 */
@Immutable
public final class AISTrack {

    AISTrack(StaticDataReport staticDataReport, Instant timeOfStaticUpdate) {
        requireNonNull(staticDataReport);
        requireNonNull(timeOfStaticUpdate);
        validateArgs(staticDataReport, null, null, timeOfStaticUpdate, null, null);

        this.staticDataReport = staticDataReport;
        this.dynamicDataReport = null;
        this.aidToNavigationReport = null;
        this.timeOfStaticUpdate = timeOfStaticUpdate;
        this.timeOfDynamicUpdate = null;
        this.timeOfAtonUpdate = null;
        this.dynamicDataHistory = null;
        this.staticDataFallback = null;

        validateState();
    }

    AISTrack(DynamicDataReport dynamicDataReport, Instant timeOfDynamicUpdate) {
        requireNonNull(dynamicDataReport);
        requireNonNull(timeOfDynamicUpdate);
        validateArgs(null, dynamicDataReport, null, null, timeOfDynamicUpdate, null);

        this.staticDataReport = null;
        this.dynamicDataReport = dynamicDataReport;
        this.aidToNavigationReport = null;
        this.timeOfStaticUpdate = null;
        this.timeOfDynamicUpdate = timeOfDynamicUpdate;
        this.timeOfAtonUpdate = null;
        this.dynamicDataHistory = null;
        this.staticDataFallback = null;

        validateState();
    }

    AISTrack(AidToNavigationReport aidToNavigationReport, Instant timeOfAtonUpdate) {
        requireNonNull(aidToNavigationReport);
        requireNonNull(timeOfAtonUpdate);
        validateArgs(null, null, aidToNavigationReport, null, null, timeOfAtonUpdate);

        this.staticDataReport = null;
        this.dynamicDataReport = null;
        this.aidToNavigationReport = aidToNavigationReport;
        this.timeOfStaticUpdate = null;
        this.timeOfDynamicUpdate = null;
        this.timeOfAtonUpdate = timeOfAtonUpdate;
        this.dynamicDataHistory = null;
        this.staticDataFallback = null;

        validateState();
    }

    AISTrack(StaticDataReport staticDataReport, DynamicDataReport dynamicDataReport, Instant timeOfStaticUpdate, Instant timeOfDynamicUpdate) {
        validateArgs(staticDataReport, dynamicDataReport, null, timeOfStaticUpdate, timeOfDynamicUpdate, null);

        this.staticDataReport = staticDataReport;
        this.dynamicDataReport = dynamicDataReport;
        this.aidToNavigationReport = null;
        this.timeOfStaticUpdate = timeOfStaticUpdate;
        this.timeOfDynamicUpdate = timeOfDynamicUpdate;
        this.timeOfAtonUpdate = null;
        this.dynamicDataHistory = null;
        this.staticDataFallback = null;

        validateState();
    }

    /**
     * Create a new AisTrack using another track to build history.
     */
    AISTrack(AISTrack oldTrack, StaticDataReport staticDataReport, Instant timeOfStaticUpdate) {
        requireNonNull(staticDataReport);
        requireNonNull(timeOfStaticUpdate);
        validateArgs(staticDataReport, oldTrack.getDynamicDataReport(), null, timeOfStaticUpdate, null, null);

        this.staticDataReport = staticDataReport;
        this.dynamicDataReport = oldTrack.getDynamicDataReport();
        this.aidToNavigationReport = oldTrack.getAidToNavigationReport();
        this.timeOfStaticUpdate = timeOfStaticUpdate;
        this.timeOfDynamicUpdate = oldTrack.getTimeOfDynamicUpdate();
        this.timeOfAtonUpdate = oldTrack.getTimeOfAtonUpdate();
        this.dynamicDataHistory = oldTrack.dynamicDataHistory;
        this.staticDataFallback = complementaryStaticData(oldTrack, staticDataReport);

        validateState();
    }

    /**
     * Create a new AisTrack using another track to build history.
     */
    AISTrack(AISTrack oldTrack, DynamicDataReport dynamicDataReport, Instant timeOfDynamicUpdate) {
        requireNonNull(dynamicDataReport);
        requireNonNull(timeOfDynamicUpdate);
        validateArgs(oldTrack.getStaticDataReport(), dynamicDataReport, null, null, timeOfDynamicUpdate, null);

        this.staticDataReport = oldTrack.getStaticDataReport();
        this.dynamicDataReport = dynamicDataReport;
        this.aidToNavigationReport = oldTrack.getAidToNavigationReport();
        this.timeOfStaticUpdate = oldTrack.getTimeOfStaticUpdate();
        this.timeOfDynamicUpdate = timeOfDynamicUpdate;
        this.timeOfAtonUpdate = oldTrack.getTimeOfAtonUpdate();
        this.dynamicDataHistory = copyDynamicHistory(oldTrack);
        this.staticDataFallback = oldTrack.staticDataFallback;

        validateState();
    }

    /**
     * Create a new AisTrack using another track to build history.
     */
    AISTrack(AISTrack oldTrack, StaticDataReport staticDataReport, DynamicDataReport dynamicDataReport, Instant timeOfStaticUpdate, Instant timeOfDynamicUpdate) {
        validateArgs(staticDataReport, dynamicDataReport, null, timeOfStaticUpdate, timeOfDynamicUpdate, null);

        this.staticDataReport = staticDataReport;
        this.dynamicDataReport = dynamicDataReport;
        this.aidToNavigationReport = oldTrack.getAidToNavigationReport();
        this.timeOfStaticUpdate = timeOfStaticUpdate;
        this.timeOfDynamicUpdate = timeOfDynamicUpdate;
        this.timeOfAtonUpdate = oldTrack.getTimeOfAtonUpdate();
        this.dynamicDataHistory = copyDynamicHistory(oldTrack);
        this.staticDataFallback = complementaryStaticData(oldTrack, staticDataReport);

        validateState();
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

    private ImmutableSortedMap<Instant, DynamicDataReport> copyDynamicHistory(AISTrack oldTrack) {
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
    }

    private void validateArgs(StaticDataReport staticDataReport, DynamicDataReport dynamicDataReport, AidToNavigationReport aidToNavigationReport, Instant timeOfStaticUpdate, Instant timeOfDynamicUpdate, Instant timeOfAtonUpdate) {
        final long mmsiStatic = staticDataReport != null ? ((AISMessage) staticDataReport).getSourceMmsi().getMmsi() : -1;
        final long mmsiDynamic = dynamicDataReport != null ? ((AISMessage) dynamicDataReport).getSourceMmsi().getMmsi() : -1;
        final long mmsiAton = aidToNavigationReport != null ? ((AISMessage) aidToNavigationReport).getSourceMmsi().getMmsi() : -1;
        if (mmsiStatic == -1 && mmsiDynamic == -1 && mmsiAton == -1)
            throw new IllegalArgumentException();
        if (mmsiStatic != -1 && mmsiDynamic != -1 && mmsiStatic != mmsiDynamic)
            throw new IllegalArgumentException("Provided constructor arguments must have same MMSI, not " + mmsiStatic + " and " + mmsiDynamic);
        // The static and the dynamic report may come from different transponder classes: on live data a vessel is
        // often heard with, say, Class A position reports and a Class B static report. Both are kept.

        final Instant timeOfLastUpdate = getTimeOfLastUpdate();
        if (timeOfLastUpdate != null) {
            if (timeOfStaticUpdate != null && !timeOfStaticUpdate.isAfter(timeOfLastUpdate))
                throw new IllegalArgumentException("Constructor arg timeOfStaticUpdate (" + timeOfStaticUpdate + ") must be after time of last update (" + timeOfLastUpdate + ")");
            if (timeOfDynamicUpdate != null && !timeOfDynamicUpdate.isAfter(timeOfLastUpdate))
                throw new IllegalArgumentException("Constructor arg timeOfDynamicUpdate (" + timeOfDynamicUpdate + ") must be after time of last update (" + timeOfLastUpdate + ")");
            if (timeOfAtonUpdate != null && !timeOfAtonUpdate.isAfter(timeOfLastUpdate))
                throw new IllegalArgumentException("Constructor arg timeOfAtonUpdate (" + timeOfAtonUpdate + ") must be after time of last update (" + timeOfLastUpdate + ")");
        }
    }

    private void validateState() {
        if (staticDataReport == null && dynamicDataReport == null && aidToNavigationReport == null)
            throw new IllegalArgumentException("A StaticDataReport or BasicDynamicDataReport or AidToNavigationReport must be provided");
        if (staticDataReport != null && timeOfStaticUpdate == null)
            throw new IllegalArgumentException("timeOfStaticUpdate cannot be null when staticDataReport is not");
        if (dynamicDataReport != null && timeOfDynamicUpdate == null)
            throw new IllegalArgumentException("timeOfDynamicUpdate cannot be null when dynamicDataReport is not");
        if (aidToNavigationReport != null && timeOfAtonUpdate == null)
            throw new IllegalArgumentException("timeOfAtonUpdate cannot be null when aidToNavigationReport is not");
        if (timeOfStaticUpdate != null && staticDataReport == null)
            throw new IllegalArgumentException("timeOfStaticUpdate cannot be provided when staticDataReport is not");
        if (timeOfDynamicUpdate != null && dynamicDataReport == null)
            throw new IllegalArgumentException("timeOfDynamicUpdate cannot be provided when dynamicDataReport is not");
        if (timeOfAtonUpdate != null && aidToNavigationReport == null)
            throw new IllegalArgumentException("timeOfAtonUpdate cannot be provided when aidToNavigationReport is not");
        if (getMmsi() <= 0) // TODO http://en.wikipedia.org/wiki/Maritime_Mobile_Service_Identity
            throw new IllegalArgumentException("MMSI " + getMmsi() + " is invalid.");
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
        return result;
    }

    public long getMmsi() {
        return dynamicDataReport != null ? ((AISMessage) dynamicDataReport).getSourceMmsi().getMmsi() :
                staticDataReport != null ? ((AISMessage) staticDataReport).getSourceMmsi().getMmsi() :
                        ((AISMessage) aidToNavigationReport).getSourceMmsi().getMmsi();
    }

    /**
     * @return the transponder class of the latest dynamic report, or of the static report if no position is known.
     * A vessel can be heard with reports of both classes; the one its positions come from is given here.
     */
    public TransponderClass getTransponderClass() {
        return dynamicDataReport != null ? dynamicDataReport.getTransponderClass() : staticDataReport != null ? staticDataReport.getTransponderClass() : null;
    }

    public Instant getTimeOfLastUpdate() {
        if (timeOfStaticUpdate == null && timeOfAtonUpdate == null)
            return timeOfDynamicUpdate;
        else if (timeOfDynamicUpdate == null && timeOfAtonUpdate == null)
            return timeOfStaticUpdate;
        else if (timeOfStaticUpdate == null && timeOfDynamicUpdate == null)
            return timeOfAtonUpdate;

        else if (timeOfStaticUpdate != null && timeOfDynamicUpdate != null && timeOfAtonUpdate != null)
            return timeOfStaticUpdate.isBefore(timeOfDynamicUpdate) ?
                    timeOfDynamicUpdate.isBefore(timeOfAtonUpdate) ? timeOfAtonUpdate : timeOfDynamicUpdate :
                    timeOfStaticUpdate;
        else if (timeOfStaticUpdate != null && timeOfDynamicUpdate != null)
            return timeOfStaticUpdate.isBefore(timeOfDynamicUpdate) ? timeOfDynamicUpdate : timeOfStaticUpdate;
        else if (timeOfDynamicUpdate != null)
            return timeOfDynamicUpdate.isBefore(timeOfAtonUpdate) ? timeOfAtonUpdate : timeOfDynamicUpdate;
        else
            return timeOfStaticUpdate.isBefore(timeOfAtonUpdate) ? timeOfAtonUpdate : timeOfStaticUpdate;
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

    public StaticDataReport getStaticDataReport() {
        return staticDataReport;
    }

    public DynamicDataReport getDynamicDataReport() {
        return dynamicDataReport;
    }

    public AidToNavigationReport getAidToNavigationReport() {
        return aidToNavigationReport;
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
     * @return latitude in degrees, or null if unavailable
     */
    public Double getLatitude()  {
        if (dynamicDataReport != null) {
            return availableCoordinate(dynamicDataReport.getLatitude());
        } else if (aidToNavigationReport != null) {
            return availableCoordinate(aidToNavigationReport.getLatitude());
        } else {
            return null;
        }
    }

    /**
     * @return longitude in degrees, or null if unavailable
     */
    public Double getLongitude()  {
        if (dynamicDataReport != null) {
            return availableCoordinate(dynamicDataReport.getLongitude());
        } else if (aidToNavigationReport != null) {
            return availableCoordinate(aidToNavigationReport.getLongitude());
        } else {
            return null;
        }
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

    /* The other part of a Message 24 pair, when staticDataReport is one part; otherwise null. */
    private final StaticDataReport staticDataFallback;

    private final Instant timeOfStaticUpdate;
    private final Instant timeOfDynamicUpdate;
    private final Instant timeOfAtonUpdate;

    /* Dynamic history of the track excluding the most recent, current value */
    private final ImmutableSortedMap<Instant, DynamicDataReport> dynamicDataHistory;
}
