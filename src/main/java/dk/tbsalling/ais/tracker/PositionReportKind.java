package dk.tbsalling.ais.tracker;

/**
 * The kinds of AIS reports from which a track gets its position.
 */
public enum PositionReportKind {

    /** A position report from a vessel or aircraft: Messages 1, 2, 3, 9, 18, 19 and 27. */
    DYNAMIC,

    /** An aid-to-navigation report: Message 21. */
    AID_TO_NAVIGATION,

    /** A base station report: Message 4. */
    BASE_STATION
}
