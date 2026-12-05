package dk.tbsalling.ais.filter;

import dk.tbsalling.ais.tracker.AISTrack;
import dk.tbsalling.aismessages.ais.messages.AidToNavigationReport;
import dk.tbsalling.aismessages.ais.messages.ShipAndVoyageData;
import dk.tbsalling.aismessages.ais.messages.StaticDataReport;
import dk.tbsalling.aismessages.ais.messages.types.ShipType;

/** A track as a filter sees it. Reads only from the track, and never throws. */
record TrackSubject(AISTrack track) implements Subject {

    @Override
    public Integer msgid() {
        return null;
    }

    @Override
    public long mmsi() {
        return track.getMmsi();
    }

    @Override
    public Integer imo() {
        return imoOf(track.getStaticDataReport());
    }

    @Override
    public Integer type() {
        ShipType type = track.getShipType();
        return type == null ? null : type.getCode();
    }

    @Override
    public String name() {
        String name = track.getShipName();
        if (name == null) {
            AidToNavigationReport aid = track.getAidToNavigationReport();
            name = aid == null ? null : aid.getName();
        }
        return name;
    }

    @Override
    public String callsign() {
        return track.getCallsign();
    }

    @Override
    public String destination() {
        return destinationOf(track.getStaticDataReport());
    }

    @Override
    public Double sog() {
        Float sog = track.getSpeedOverGround();
        return sog == null ? null : (double) sog;
    }

    @Override
    public Double cog() {
        Float cog = track.getCourseOverGround();
        return cog == null ? null : (double) cog;
    }

    @Override
    public Double lat() {
        return track.getLatitude();
    }

    @Override
    public Double lng() {
        return track.getLongitude();
    }

    /** Only Message 5 carries an IMO number; 0 means that none is given. */
    static Integer imoOf(StaticDataReport report) {
        if (report instanceof ShipAndVoyageData voyage && voyage.getImo() != null && voyage.getImo().getImo() > 0)
            return voyage.getImo().getImo();
        return null;
    }

    /** Only Message 5 carries a destination. */
    static String destinationOf(StaticDataReport report) {
        return report instanceof ShipAndVoyageData voyage ? voyage.getDestination() : null;
    }
}
