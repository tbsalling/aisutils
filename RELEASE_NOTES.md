# Release Notes

## [2.1.1] – 2026-12-10

### New Features
- **Track expiry policy**: `AISTrackerOptions.withExpiryPolicy(TrackExpiryPolicy)` lets the application decide per track when it is deleted. The policy is given the track as an immutable snapshot, the time its last usable position was heard, the kind of report that position came from (`PositionReportKind`: `DYNAMIC`, `AID_TO_NAVIGATION` or `BASE_STATION`) and the evaluation time. It replaces the default rule of 30 minutes without any update. A policy which throws for a track is logged; that track is kept and the others are still judged.
- **Expiry on a silent feed**: `AISTracker.expireTracks(Instant)` evaluates expiry at a given time, from any thread, and returns the number of tracks deleted. `AISTrackerOptions.withScheduledExpiry(Duration)` has the tracker do it at a fixed interval, optionally by a `Clock` of your own. Neither moves the tracker's wallclock, so later messages are not refused. Without them tracks still expire only as messages arrive, as before.
- **Time of position heard**: `AISTrack.getTimeOfLastUsablePosition()` and `getKindOfLastUsablePosition()` tell when and from what kind of report the track last got a usable position. The time is the reception time in the metadata of the message, kept apart from the timestamp which orders the updates. Static reports and reports without an available position leave it unchanged.
- **Explicit heard time**: `AISTracker.update(message, timeTrackerUpdated, timeHeardByReceiver)` uses the supplied heard time for position expiry, even when message metadata has a different reception time.
- **Base stations**: base station reports (Message 4) create and update tracks, with `AISTrack.getBaseStationReport()`, `getTimeOfBaseStationUpdate()`, coordinates and the usual events.
- **Tracker options**: `new AISTracker(AISTrackerOptions)` configures message filter, history length, base station tracking and expiry in one place. The existing constructors remain.
- **Identifiable deletions**: `AisTrackDeletedEvent.getEventId()` gives each deletion an id of its own.

### Changes in behaviour
- **Base stations are tracked by default**, also by the existing constructors `AISTracker()`, `AISTracker(Predicate)` and `AISTracker(Predicate, Duration)`. Applications will see tracks and events for base stations, which were ignored before. `AISTrackerOptions.defaults().withBaseStationsTracked(false)` gives the earlier behaviour.
- **An MMSI heard with several kinds of position reports**: `AISTrack.getLatitude()` and `getLongitude()` answer from the latest accepted report carrying a position, whichever kind it is; a vessel's position report used to win over an aid-to-navigation report regardless of age. An aid-to-navigation report for an MMSI which already has a track no longer discards the static and dynamic data of that track.
- **A track updated while it is being judged is not deleted**: a track is only deleted if it is unchanged since expiry was evaluated for it.
- **`update(AISMessage)`** uses the system time when the metadata of the message has no reception time; it threw `NullPointerException`.

---

## [2.1.0] – 2026-12-05

### New Features
- **Track filter**: `FilterFactory.newTrackFilter(expression)` returns a `Predicate<AISTrack>`, which tells whether a vessel, as the tracker knows it, satisfies a filter expression. It speaks the same language as the expression filter for messages (without `msgid`), reads everything from the track and keeps no state.
- **Vessel fields in filter expressions**: `imo`, `type` (ship type code), `name`, `callsign`, `destination` and `mid` (the country code in the MMSI). A static message is judged by what it carries; a position message by what its vessel has told earlier.
- **Text comparison**: `=`, `!=`, `in ('A', 'B')`, `not in`, and `like` / `not like` with `*` and `?` as wildcards, e.g. `name like 'MAERSK*'`. Case is ignored.
- **`not` and parentheses**: `not (sog < 1 or mid = 219)`. `not` binds tighter than `and`, which binds tighter than `or`.
- **Lists kept by the caller**: `imo in list(sanctioned)`, with `FilterFactory.newExpressionFilter(expression, lists)` and `newTrackFilter(expression, lists)`. The list is looked up at every test, so it can be replaced while the filter is in use.

### Changes in behaviour
- **Vessels heard with both transponder classes**: `AISTracker` now keeps a static report and a position report for the same MMSI even when they come from different transponder classes, for instance Class A position reports and a Class B static report. It used to refuse the second one with `IllegalArgumentException`, which on live data happened for several percent of all vessels. `AISTrack.getTransponderClass()` gives the class of the position report.
- **Mixed `and` / `or` without parentheses**: `a or b and c` now means `a or (b and c)`. Before, a chain mixing the two was evaluated in a way which depended on the order they were written in. Expressions using only `and` or only `or` are unchanged.
- **Expression filter and unknown vessels**: testing a message whose vessel the internal tracker cannot follow no longer throws; the message is judged by what it carries.
- **Error texts**: an unknown word in an expression is now reported as one word, where it starts, rather than letter by letter.

### Improvements
- **No ANTLR warning**: the filter parser is generated with ANTLR 4.13.2, the same version as the runtime. Creating a filter no longer prints "ANTLR Tool version 4.12.0 used for code generation does not match the current runtime version 4.13.2" on stderr.
- **Quiet tests**: passing tests no longer print to the console.

---

## [2.0.1] – 2026-12-05

### Bug Fixes
- **Track history**: `AISTracker` now fills `AISTrack.getDynamicDataHistory()`. It was always empty, because updated tracks were built without the previous track's history. Pruning now drops the entries older than the maximum age (it kept them and dropped the recent ones) and no longer changes `getTimeOfDynamicUpdate()`. Two reports with the same timestamp no longer break the history.
- **Message 24 (class B static data)**: Part A (name) and Part B (call sign, ship type, dimensions) no longer overwrite each other. `AISTrack.getShipName()`, `getCallsign()`, `getShipType()` and the dimension getters answer from whichever part carries the value. `getStaticDataReport()` still returns the most recent report.
- **Filter expressions**: a malformed or empty expression now throws `IllegalArgumentException` with the position and reason. Before, it threw a bare `IllegalStateException`, or silently ignored trailing text while ANTLR printed the error on stderr.
- **Dimensions of tracks without static data**: `AISTrack.getToBow()`, `getToStern()`, `getToPort()` and `getToStarboard()` return `null` for a track that has only dynamic data. They threw `NullPointerException`, and so did `toString()` and the KML export for such a track.

### Improvements
- **History length**: new constructor `AISTracker(Predicate<AISMessage>, Duration)` sets how long dynamic history is kept; `Duration.ZERO` keeps none. The default stays 6 hours. Because history is now really kept, long-running trackers use more memory than with 2.0.0; pass a shorter duration if that matters.
- **Filter expressions**: `lat` and `lng` accept whole numbers, e.g. `lat > 55`.

---

## [2.0.0] – 2026-12-04

### Breaking Changes
- **Double-precision coordinates**: `AISTrack.getLatitude()` and `getLongitude()` now return `Double` rather than `Float`. Applications must update their source and recompile.
- **Unavailable values**: Unavailable track coordinates, speed, and course now return `null`. Heading and timestamp fields may also return `null`, as decoded by AISmessages 6.0.0. Numeric expression filters do not match missing readings, including for `!=`.
- **AISmessages 6.0.0**: Its public API is not binary-compatible with 5.x and its decoded values have changed. Applications using it directly must recompile and review its upgrade notes.

### New Features
- **KML Export**: New `KMLExporter` class allows exporting tracked vessel positions to KML format for visualization in Google Earth and other compatible applications. Supports exporting all tracks or a single track.

### Improvements
- **Java 25**: Updated minimum Java version requirement to Java 25, enabling use of modern language features.
- **Updated dependencies**: Upgraded `aismessages` to 6.0.0 and Guava to 33.7.2-jre.
- **Comprehensive test coverage**: Added unit tests using the Arrange-Act-Assert pattern with Mockito for mocked dependencies.
- **KML numeric formatting**: Coordinates and numeric values use decimal points regardless of the system locale.

### Bug Fixes
- Removed Java module descriptor (`module-info.java`) to resolve compatibility issues with downstream projects.

---

## [1.1.4] – 2023-03-08

### Improvements
- Build tooling maintenance release.

---

## [1.1.3] – 2023-03-08

### Improvements
- Added NMEA sample data files for testing and development use.
- Restored Javadoc generation (reverted earlier skip) with `failOnError=false` to allow clean builds.
- Updated Maven release plugin to 3.0.0-M7.

---

## [1.1.2] – 2023-03-08

### Improvements
- **Removed logging dependencies**: Eliminated the `log4j` and `slf4j` dependencies. The library now uses no external logging framework, reducing dependency footprint and avoiding log4j vulnerability exposure.
- **Java module support**: Added `module-info.java` to make AISutils a proper Java module.
- **JUnit 5**: Migrated test suite from JUnit 4 to JUnit 5 (Jupiter).
- **Updated `aismessages`** to version 3.3.1.
- Resolved deprecation warnings across the codebase.

---

## [1.1.1] – 2022-01-29

### Bug Fixes
- Fixed `NullPointerException` errors that occurred when processing AtoN (Aid to Navigation) reports with missing optional fields.

---

## [1.1.0] – 2022-01-25

### New Features
- **AtoN tracking**: The `AISTracker` now handles AIS message type 21 (Aid to Navigation Reports). AtoN stations are tracked alongside vessel tracks.

### Improvements
- Updated `aismessages` library to 3.2.3.
- Updated all dependencies to current stable versions.

### Security
- Updated `log4j` to 2.17.1 to address CVE-2021-44228 (Log4Shell) and follow-on security advisories (CVE-2021-45046, CVE-2021-45105, CVE-2021-44832).

---

## [1.0.0] – 2018-08-01

### Initial Release

First public release of AISutils, a Java library for processing AIS (Automatic Identification System) messages.

#### AIS Tracker
- **`AISTracker`**: Consolidates information from multiple AIS message types (types 1, 2, 3, 5, 18, 19 and more) to build and maintain complete vessel state (`AISTrack`) over time.
- Tracks vessel name, callsign, MMSI, ship type, position, speed over ground (SOG), course over ground (COG), true heading, and vessel dimensions.
- Thread-safe: tracker state can be queried from multiple threads simultaneously.
- **Track lifecycle events** via Google Guava `EventBus`:
  - `AisTrackCreatedEvent` – fired when a new vessel is first seen.
  - `AisTrackUpdatedEvent` – fired when any track data is updated.
  - `AisTrackDynamicsUpdatedEvent` – fired when position or motion data changes.
  - `AisTrackDeletedEvent` – fired when a stale track is removed.
- Automatic pruning of stale tracks at configurable intervals.

#### AIS Filter
- **Expression Filter**: Free-text filter expressions evaluated against AIS messages. Examples:
  - `msgid=3`
  - `msgid in (1, 2, 3, 5)`
  - `mmsi > 100000000 and mmsi < 219000000`
  - `sog > 5.0`
  - `lat > 55.0 and lat < 55.5 and lng > 10.0 and lng < 10.5`
- **Doublet Filter**: Removes duplicate AIS messages within a configurable sliding time window (e.g. 15 seconds), useful for multi-receiver deployments with overlapping coverage areas.
- All filters implement `Predicate<AISMessage>` and can be composed using `and()`, `or()`, and `negate()`.
- Filters can be supplied directly to `AISTracker` to pre-filter incoming messages.
- `FilterFactory` provides a single entry point for creating filter instances.

#### Availability
- Published to [Maven Central](https://mvnrepository.com/artifact/dk.tbsalling/aisutils).
