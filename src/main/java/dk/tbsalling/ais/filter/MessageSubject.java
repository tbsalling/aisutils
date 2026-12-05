package dk.tbsalling.ais.filter;

import dk.tbsalling.ais.tracker.AISTrack;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.ais.messages.DynamicDataReport;
import dk.tbsalling.aismessages.ais.messages.StaticDataReport;
import dk.tbsalling.aismessages.ais.messages.types.ShipType;

/**
 * A message as a filter sees it. What the message carries itself is read from the message.
 * What it does not carry is read from the vessel's track: the position of a vessel when the
 * message is a static report, its name when the message is a position report.
 *
 * @param track what is known about the vessel from earlier messages, or null.
 */
record MessageSubject(AISMessage message, AISTrack track) implements Subject {

    @Override
    public Integer msgid() {
        return message.getMessageType().getCode();
    }

    @Override
    public long mmsi() {
        return message.getSourceMmsi().getMmsi();
    }

    // ---- vessel: from a static report itself, otherwise from the track ----

    private TrackSubject known() {
        return track == null ? null : new TrackSubject(track);
    }

    @Override
    public Integer imo() {
        Integer own = message instanceof StaticDataReport report ? TrackSubject.imoOf(report) : null;
        return own != null || track == null ? own : known().imo();
    }

    @Override
    public Integer type() {
        ShipType own = message instanceof StaticDataReport report ? report.getShipType() : null;
        return own != null ? Integer.valueOf(own.getCode()) : track == null ? null : known().type();
    }

    @Override
    public String name() {
        String own = message instanceof StaticDataReport report ? report.getShipName() : null;
        return FilterExpressionVisitor.normalise(own) != null || track == null ? own : known().name();
    }

    @Override
    public String callsign() {
        String own = message instanceof StaticDataReport report ? report.getCallsign() : null;
        return FilterExpressionVisitor.normalise(own) != null || track == null ? own : known().callsign();
    }

    @Override
    public String destination() {
        String own = message instanceof StaticDataReport report ? TrackSubject.destinationOf(report) : null;
        return FilterExpressionVisitor.normalise(own) != null || track == null ? own : known().destination();
    }

    // ---- position: from a position report itself; for a static report, from the track ----

    @Override
    public Double sog() {
        if (message instanceof DynamicDataReport report)
            return (double) report.getSpeedOverGround();
        return message instanceof StaticDataReport && track != null ? known().sog() : null;
    }

    @Override
    public Double cog() {
        if (message instanceof DynamicDataReport report)
            return (double) report.getCourseOverGround();
        return message instanceof StaticDataReport && track != null ? known().cog() : null;
    }

    @Override
    public Double lat() {
        if (message instanceof DynamicDataReport report)
            return Double.valueOf(report.getLatitude());
        return message instanceof StaticDataReport && track != null ? known().lat() : null;
    }

    @Override
    public Double lng() {
        if (message instanceof DynamicDataReport report)
            return Double.valueOf(report.getLongitude());
        return message instanceof StaticDataReport && track != null ? known().lng() : null;
    }
}
