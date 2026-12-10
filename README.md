# AISutils

AISutils is a valuable package of utility software to process AIS messages.

Currently it consist of a Tracker which can maintain the state of individual vessels between AIS messages received over time. Soon there will also be
free-text filter expressions for AIS messages, event triggering, message archiving in Big Data stores, export of KML-files for Google Earth, and more.

## AIS Tracker

### The problem
Different types of AIS messages carry different types of information about the same physical
vessel. For instance a vessel's name is carried in messages of type 5, whereas its position
can be carried in messages of type 1.

In order to collect the complete information about a vessel, information split across different
AIS messages must therefore be collected and consolidated. This is what the tracker does. Feed it
with a AIS messages in NMEA format - and you will get Tracks in return.

### Demo
So, consider that you have a finite or continuous stream of AIS data in NMEA format.
Something like this:

```
    ...
    !AIVDM,1,1,,A,15Mv5v?P00IS0J`A86KTROvN0<5k,0*12
    !AIVDM,1,1,,A,15Mwd<PP00ISfGpA7jBr??vP0<3:,0*04
    !AIVDM,2,1,4,B,55MwW7P00001L@?;GS0<51B08Thj0TdpE800000P0hD556IE07RlSm6P0000,0*0B
    !AIVDM,2,2,4,B,00000000000,2*23
    !AIVDM,1,1,,A,15N7th0P00ISsi4A5I?:fgvP2<40,0*06
    !AIVDM,1,1,,A,15NIEcP000ISrjPA8tEIBq<P089=,0*63
    !AIVDM,1,1,,B,15MuS0PP00IS00HA8gEtSgvN0<3U,0*61
    !AIVDM,1,1,,A,16K8Au@000awU:FD9l?JcnrP289D,0*15
    !AIVDM,1,1,,A,15MwP=0000ISS5lA7=qJ57jL05Ip,0*0D
    ...
```

Then you feed it into the tracker from a regular Java InputStream:

``` java

    public class DemoApp {

        public static void main(String [] args) throws IOException {
            InputStream inputStream = ...

            // Start tracking
            AisTracker tracker = new AisTracker();
            tracker.update(inputStream);
            ...
        }

    }
```

As the tracker is reading the stream, it builds and maintains the state of each track. Information about the tracker and each
track can be read out at any time from any thread:

``` java

    public class DemoApp {

        public printSomething {
            // Get stats from tracker
            System.out.println("No. of current tracks in tracker: " + tracker.getNumberOfAisTracks());

            // Get all tracks from tracker
            Set<AisTrack> tracks = tracker.getAisTracks();
            AisTrack aRandomTrack = tracks.iterator().next();
            System.out.println("A random MMSI " + aRandomTrack.getMmsi());

            // Get a specific track from tracker
            AisTrack track = tracker.getAisTrack(219997000);
            System.out.println(
                "Tracking vessel with name: " + track.getShipName() +
                ", callsign: " + track.getCallsign() +
                " currently cruising at " + track.getSpeedOverGround() + " knots."
            );
        }

    }
```

In addition to this, it is possible register event listeners, so that your application is instantly notified
whenever a track is created, updated, or deleted. The mechanism works like this:

``` java

    import com.google.common.eventbus.Subscribe;
    import dk.tbsalling.ais.tracker.AisTrack;
    import dk.tbsalling.ais.tracker.AisTracker;
    import dk.tbsalling.ais.tracker.events.AisTrackCreatedEvent;
    import dk.tbsalling.ais.tracker.events.AisTrackDeletedEvent;
    import dk.tbsalling.ais.tracker.events.AisTrackDynamicsUpdatedEvent;
    import dk.tbsalling.ais.tracker.events.AisTrackUpdatedEvent;
    ...

    public class EventDemoApp {

        public static void main(String [] args) throws IOException, InterruptedException {

            // Create the tracker
            AisTracker tracker = new AisTracker();

            // Register event listeners
            tracker.registerSubscriber(new Object() {
                @Subscribe
                public void handleEvent(AisTrackCreatedEvent event) {
                    System.out.println("CREATED: " + event.getAisTrack());
                }

                @Subscribe
                public void handleEvent(AisTrackUpdatedEvent event) {
                    System.out.println("UPDATED: " + event.getAisTrack());
                }

                @Subscribe
                public void handleEvent(AisTrackDynamicsUpdatedEvent event) {
                    System.out.println("UPDATED DYNAMICS: " + event.getAisTrack());
                }

                @Subscribe
                public void handleEvent(AisTrackDeletedEvent event) {
                    System.out.println("DELETED: " + event.getAisTrack());
                }
            });

            // Feed AIS Data into tracker
            InputStream aisInputStream = ...;
            tracker.update(aisInputStream);
        }
    }
```

As the input stream is read, this will produce output like this:

```
CREATED: AisTrack{mmsi=258315000, transponderClass=A, callsign='LFNA', shipName='FALKVIK', shipType=CargoNoAdditionalInfo, toBow=40, toStern=10, toStarboard=5, toPort=4, latitude=null, longitude=null, speedOverGround=null, courseOverGround=null, trueHeading=null, second=null}
CREATED: AisTrack{mmsi=440009390, transponderClass=A, callsign='null', shipName='null', shipType=null, toBow=null, toStern=null, toStarboard=null, toPort=null, latitude=37.452908, longitude=126.611946, speedOverGround=0.0, courseOverGround=55.2, trueHeading=511, second=15}
UPDATED: AisTrack{mmsi=366970360, transponderClass=A, callsign='null', shipName='null', shipType=null, toBow=null, toStern=null, toStarboard=null, toPort=null, latitude=29.93085, longitude=-90.2198, speedOverGround=0.0, courseOverGround=116.1, trueHeading=511, second=15}
UPDATED DYNAMICS: AisTrack{mmsi=366970360, transponderClass=A, callsign='null', shipName='null', shipType=null, toBow=null, toStern=null, toStarboard=null, toPort=null, latitude=29.93085, longitude=-90.2198, speedOverGround=0.0, courseOverGround=116.1, trueHeading=511, second=15}
CREATED: AisTrack{mmsi=244670316, transponderClass=A, callsign='null', shipName='null', shipType=null, toBow=null, toStern=null, toStarboard=null, toPort=null, latitude=51.89475, longitude=4.379285, speedOverGround=0.0, courseOverGround=70.6, trueHeading=511, second=14}
CREATED: AisTrack{mmsi=205264890, transponderClass=A, callsign='null', shipName='null', shipType=null, toBow=null, toStern=null, toStarboard=null, toPort=null, latitude=51.309635, longitude=4.3227935, speedOverGround=0.0, courseOverGround=338.0, trueHeading=339, second=15}
...
```

### Base stations

Base station reports (AIS message 4) are tracked like other position reports. A base station gets an `AISTrack`
with its position, and the tracker publishes the usual created, updated, dynamics-updated and deleted events for it:

``` java
AISTrack station = tracker.getAisTrack(2444012);
BaseStationReport report = station.getBaseStationReport();   // the latest report
Instant updated = station.getTimeOfBaseStationUpdate();      // when the tracker was updated with it
Double latitude = station.getLatitude();                     // null if the station reports no position
Double longitude = station.getLongitude();
```

This holds for all constructors of `AISTracker`, also the ones which existed before; earlier versions ignored
base stations. To leave them out, turn it off:

``` java
AISTracker tracker = new AISTracker(AISTrackerOptions.defaults().withBaseStationsTracked(false));
```

`AISTrackerOptions` carries the whole configuration of a tracker. `AISTrackerOptions.defaults()` is the same as
`new AISTracker()`; change what you need with `withMessageFilter(...)`, `withDynamicDataHistoryMaxAge(...)`,
`withBaseStationsTracked(...)`, `withExpiryPolicy(...)` and `withScheduledExpiry(...)`.

### Track expiry

A track which is no longer heard is deleted, and an `AisTrackDeletedEvent` is published. If the vessel is heard
again later, it gets a new track.

By default a track is deleted when it has had no update of any kind for more than 30 minutes. A static report
counts as an update, so a vessel which only sends its name keeps its track, and its last position, alive.

#### Deciding per track

To decide differently, give the tracker a `TrackExpiryPolicy`. It replaces the default rule. It is asked about one
track at a time and is given

- the track, as an immutable snapshot;
- the time when the last usable position of the track was heard;
- the kind of report that position came from: `DYNAMIC` (a vessel or aircraft), `AID_TO_NAVIGATION` or `BASE_STATION`;
- the time at which expiry is evaluated.

``` java
TrackExpiryPolicy policy = (track, positionHeard, kind, now) -> {
    if (positionHeard == null)   // only static reports heard, or no position available
        return track.getTimeOfLastUpdate().isBefore(now.minus(Duration.ofMinutes(30)));
    Duration maxAge = switch (kind) {
        case DYNAMIC -> Duration.ofMinutes(10);
        case AID_TO_NAVIGATION -> Duration.ofMinutes(30);
        case BASE_STATION -> Duration.ofHours(1);
    };
    return positionHeard.isBefore(now.minus(maxAge));
};

AISTracker tracker = new AISTracker(AISTrackerOptions.defaults().withExpiryPolicy(policy));
```

A position is usable when both latitude and longitude are available; 0° is a position like any other. Static
reports, and reports without an available position, leave the time and the kind as they were. So with a policy
like the one above, static updates do not keep a track alive. The two values are null for a track which never had
a usable position; the policy decides what happens to those. The same values can be read from the track with
`getTimeOfLastUsablePosition()` and `getKindOfLastUsablePosition()`.

The policy decides the boundary too: the one above keeps a vessel heard exactly 10 minutes ago. If the policy
throws an exception for a track, the exception is logged (`java.util.logging`, logger
`dk.tbsalling.ais.tracker.AISTracker`), that track is kept, and the other tracks are still judged.

#### Two kinds of time

The tracker keeps two times apart:

- The *tracker update time* orders the updates. It is the `timeTrackerUpdated` given to either
  `update(message, timeTrackerUpdated)` or `update(message, timeTrackerUpdated, timeHeardByReceiver)`.
  With `update(message)`, it is the reception time in the message metadata, or the system time if there is none.
  It must never go backwards; a message older than the previous one is refused. It is what `getTimeOfLastUpdate()`,
  `getTimeOfDynamicUpdate()` and the like return, and it drives the tracker's wallclock.
- The time a *position was heard* is the reception time in the metadata of the message, and the tracker update time
  only if the metadata has none. Alternatively, `update(message, timeTrackerUpdated, timeHeardByReceiver)` explicitly
  supplies `timeHeardByReceiver`, overriding the metadata. It is what `getTimeOfLastUsablePosition()` returns and what a policy is given.
  It is the time of the latest accepted report with a usable position, also if that report was heard before an earlier one.

When replaying a recording with timestamps of your own, the two differ. A report without a position updates the
track, so `getLatitude()` returns null afterwards, but the time the position was last heard stays that of the
earlier report.

#### When the feed is silent

As messages arrive, the tracker evaluates expiry about once a minute, at the timestamp of the latest message. When
no messages arrive, that does not happen. There are two ways to have tracks expire anyway.

Call `expireTracks` yourself, from any thread, with the time to judge at. It returns the number of tracks deleted:

``` java
int deleted = tracker.expireTracks(Instant.now());
```

Or let the tracker do it at a fixed interval:

``` java
AISTracker tracker = new AISTracker(AISTrackerOptions.defaults()
    .withExpiryPolicy(policy)
    .withScheduledExpiry(Duration.ofSeconds(30)));
...
tracker.shutdown();   // also stops the scheduled expiry
```

Scheduled expiry is off unless asked for. It takes the time from the system clock, or from a `Clock` given as a
second argument, and one evaluation ends before the next begins.

Neither of the two moves the tracker's wallclock. Evaluating at a time later than the latest message does not cause
later messages to be refused, and does not change when expiry is evaluated as messages arrive. Both work with the
default 30 minute rule as well as with a policy.

#### Deletion is safe against updates

The policy is called without the tracker being locked, so the tracker can be updated and read meanwhile, and several
evaluations can run at once. A track is only deleted if it is still the track that was judged. If it was updated,
or was deleted and created anew, while the policy was deciding, it stays, and is judged again next time.

Each deletion is published as exactly one `AisTrackDeletedEvent`, which carries the deleted track and an id of its
own:

``` java
@Subscribe
public void handleEvent(AisTrackDeletedEvent event) {
    UUID deletion = event.getEventId();     // unique to this deletion
    AISTrack track = event.getAisTrack();   // the track as it was when deleted
}
```

A vessel whose track is deleted, heard again and deleted again gives two events with different ids. Events are
delivered asynchronously, as all events of the tracker are.

## AIS Filter

The AIS filter package offers a number of different filters, which can be used to filter AIS messages in a stream of messages.
All filters are implemented as Java Predicates, like this:

```
Predicate<AISMessage> filter = ...;
```

Filters can be used as-is/standalone by applying them to AISMessages, or they can supplied to e.g. the AISTracker 
to filter the AISMessages used to update tracks by e.g. geography, ship type or to avoid duplicate messages. An AISTracker
using a filter, can be instantiated like this:

```
Predicate<AISMessage> filter = ...;
AisTracker tracker = new AisTracker(filter);
```

The tracker keeps the earlier dynamic reports of each track for 6 hours; read them with
`AISTrack.getDynamicDataHistory()`. A second constructor argument changes that duration, and
`Duration.ZERO` keeps no history:

```
AISTracker tracker = new AISTracker(filter, Duration.ofHours(1));
```

Filters can be chained by applying the 'and', 'or' and 'negate' features of the Java Predicate<> interface.

### Expression filter
The expression filter class allows the programmer (or end user) to express a filter expression in free text, 
and apply this against AISMessages.

The filter is instantiated from the FilterFactory like this:

```
Predicate<AISMessage> expressionFilter = FilterFactory.newExpressionFilter("msgid=3");
```

This expressionFilter will return true only for AISMessages of type 3.

The expression grammar supports a number of free text expressions. Other possible expressions are:

```
FilterFactory.newExpressionFilter("msgid=3 or msgid=5");
FilterFactory.newExpressionFilter("msgid in (1, 2, 3, 5)");
FilterFactory.newExpressionFilter("msgid not in (1, 2, 3, 5)");
FilterFactory.newExpressionFilter("mmsi > 100000000 and mmsi < 219000000 and msgid in (1, 2, 3, 5)");
FilterFactory.newExpressionFilter("sog > 5.0");
FilterFactory.newExpressionFilter("cog < 180.0");
FilterFactory.newExpressionFilter("lat > 55.0 and lat < 55.5 and lng > 10.0 and lng < 10.5");
FilterFactory.newExpressionFilter("name like 'MAERSK*' or callsign = 'OWIJ'");
FilterFactory.newExpressionFilter("mid in (219, 220) and type = 35");
FilterFactory.newExpressionFilter("not (sog < 1 or imo in (9288710, 9247443))");
etc.
```

The fields are:

| Field | Meaning |
|---|---|
| `msgid` | AIS message type, 1-27 |
| `mmsi` | the MMSI |
| `mid` | the country code in the MMSI (Maritime Identification Digits), e.g. 219 and 220 for Denmark |
| `imo` | IMO number |
| `type` | ship type code as transmitted, e.g. 35 for military operations |
| `name`, `callsign`, `destination` | texts, compared without regard to case |
| `sog`, `cog` | speed over ground in knots, course over ground in degrees |
| `lat`, `lng` | position in degrees |

Numbers are compared with `=`, `!=`, `<`, `<=`, `>`, `>=`, `in (...)` and `not in (...)`.
Texts are compared with `=`, `!=`, `in ('A', 'B')`, `not in (...)`, and with `like` and `not like`,
where `*` in the pattern stands for any run of characters and `?` for exactly one: `name like 'MHV 8*'`.
Texts are written in single or double quotes.

Comparisons are combined with `not`, `and`, `or` and parentheses. `not` binds tighter than `and`,
which binds tighter than `or`.

#### Lists kept by the caller

A long or changing set of values need not be written into the expression. Name a list instead,
and hand the filter a function which looks lists up:

```
Map<String, Collection<?>> lists = new ConcurrentHashMap<>();
lists.put("sanctioned", Set.of(9288710, 9247443));

Predicate<AISMessage> filter = FilterFactory.newExpressionFilter("imo in list(sanctioned)", lists::get);
```

The function is asked every time the filter is tested, so a list can be replaced at any time;
hand out a new collection when the content changes. A list can hold numbers or texts. An
expression which names a list the function does not know is rejected.

A malformed or empty expression makes `newExpressionFilter` throw an `IllegalArgumentException`
whose message tells the position and the reason.

A value which is not known does not match any comparison, including `!=` and `not in`:
a position which is unavailable, or the name of a vessel which has not told it yet.

A message is judged by what it carries itself, and otherwise by what its vessel has told
earlier: static messages use the latest tracked position, speed and course for the same
MMSI, and position messages use the latest tracked name, call sign, IMO number, ship type
and destination. The filter therefore remembers vessels between messages.

### Track filter

To ask about a vessel rather than about a message, filter tracks. A track filter speaks
the same language, and answers for an `AISTrack` from the `AISTracker`:

```
Predicate<AISTrack> navy = FilterFactory.newTrackFilter("mid in (219, 220) and type = 35");

tracker.getAisTracks().stream().filter(navy).forEach(...);
```

A track filter reads everything from the track it is shown and remembers nothing, so a
track can be tested again whenever it has changed. `msgid` cannot be used, as a track is
not a message. `newTrackFilter(expression, lists)` takes lists like the expression filter.

### Doublet filter
In some systems it is normal to observe duplicate AIS messages in the message stream. This
happens for instance in systems where several AIS receivers have overlapping geographical
receival areas. In this case a transmission from a vessel can be picked up by more than one 
receiver and thus cause doublets in the message stream.

The doublet filter works by appying a sliding time window over the message stream. If a message
occurs more than one time inside a time window of, say, 15 seconds, then only the first message
will pass through the filter.

Duplicate filters are also instantiated through the FilterFactory class, like this:

```
Predicate<AISMessage> doubletFilter = FilterFactory.newDoubletFilter(15, TimeUnit.SECONDS);
```

## KML Export

The KML exporter allows you to export AIS vessel tracks to KML (Keyhole Markup Language) format for visualization in Google Earth and other KML-compatible applications.

### Export vessel positions to KML

The KMLExporter class provides static methods to export one or more vessel tracks to KML format:

```java
import dk.tbsalling.ais.exporter.KMLExporter;
import dk.tbsalling.ais.tracker.AISTrack;
import dk.tbsalling.ais.tracker.AISTracker;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

public class MyApp {

    public static void main(String [] args) throws IOException {
        // Create and update tracker
        AISTracker tracker = new AISTracker();
        InputStream aisInputStream = ...;
        tracker.update(aisInputStream);
        
        // Get all tracked vessels
        Set<AISTrack> tracks = tracker.getAisTracks();
        
        // Export to KML file
        try (FileWriter writer = new FileWriter("vessels.kml")) {
            KMLExporter.exportToKML(tracks, writer);
        }
        
        // You can now open vessels.kml in Google Earth!
    }
}
```

The exported KML file includes detailed information for each vessel:
- Vessel name (or MMSI if name is unavailable)
- Position (latitude/longitude)
- MMSI, callsign, ship type
- Speed over ground and course over ground
- Heading
- Vessel dimensions (length and beam)
- Last update timestamp

Each vessel is represented as a KML Placemark with a Point geometry at its current position.
Tracks without an available latitude or longitude are omitted.

### Export a single vessel

You can also export a single vessel track:

```java
AISTrack track = tracker.getAisTrack(219997000);  // Get specific track by MMSI
try (FileWriter writer = new FileWriter("vessel.kml")) {
    KMLExporter.exportSingleTrackToKML(track, writer);
}
```

## Upgrading to AISutils 2.0.0

AISutils 2.0.0 requires Java 25 and AISmessages 6.0.0. The return types of
`AISTrack.getLatitude()` and `getLongitude()` have changed from `Float` to
`Double` to retain the precision of AISmessages 6.0.0. Recompile downstream
applications and update any variables that hold these values.

Unavailable coordinates, speed, and course are returned as `null`; unavailable
heading and timestamp values can also be `null`. AISmessages 6.0.0 has additional
binary-incompatible API and decoded-value changes, so applications using that
library directly should review its upgrade notes as well.

## How to get, build and include AISutils in your project
You do not need to compile AISutils yourself. It is available in [Maven Central](https://mvnrepository.com/artifact/dk.tbsalling/aisutils). So if you are using Maven, 
all you need to do is add these lines to your pom.xml:

``` xml
<dependency>
    <groupId>dk.tbsalling</groupId>
    <artifactId>aisutils</artifactId>
    <version>2.1.1</version>
</dependency>
```

If you need a bleeding edge version, which is not yet released, then you can download AISutils from Github and and build yourself it using maven:

```
$ git clone git@github.com:tbsalling/aisutils.git
...
$ cd aisutils/
$ mvn install
```

The test suite runs offline using the AIS samples already in `src/test/resources`;
synthetic messages cover specific boundary and unavailable-value cases.

Then add this to the pom.xml file of your own Java Maven project:

```
<dependency>
    <groupId>dk.tbsalling</groupId>
    <artifactId>aisutils</artifactId>
    <version>2.1.1</version>
</dependency>
```

Roadmap
-------
More advanced free-text filter expressions for AIS messages
event triggering
message archiving in Big Data stores
~~export of KML-files for Google Earth~~ (implemented)