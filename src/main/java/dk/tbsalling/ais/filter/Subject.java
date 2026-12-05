package dk.tbsalling.ais.filter;

/**
 * What a filter expression is tested against: a message together with what is known about its
 * vessel, or a track. A value that is not known is null, and a comparison with it is false.
 */
interface Subject {

    /** AIS message type, or null when the subject is not a message. */
    Integer msgid();

    long mmsi();

    Integer imo();

    /** Ship type code as transmitted (ITU-R M.1371 Table 53). */
    Integer type();

    String name();

    String callsign();

    String destination();

    Double sog();

    Double cog();

    Double lat();

    Double lng();
}
