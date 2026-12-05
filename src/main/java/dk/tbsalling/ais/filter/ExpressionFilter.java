/*
 * AISUtils
 * - a java-based library for processing of AIS messages received from digital
 * VHF radio traffic related to maritime navigation and safety in compliance with ITU 1371.
 *
 * (C) Copyright 2011- by S-Consult ApS, DK31327490, http://s-consult.dk, Denmark.
 *
 * Released under the Creative Commons Attribution-NonCommercial-ShareAlike 3.0 Unported License.
 * For details of this license see the nearby LICENCE-full file, visit http://creativecommons.org/licenses/by-nc-sa/3.0/
 * or send a letter to Creative Commons, 171 Second Street, Suite 300, San Francisco, California, 94105, USA.
 *
 * NOT FOR COMMERCIAL USE!
 * Contact sales@s-consult.dk to obtain a commercially licensed version of this software.
 *
 */

package dk.tbsalling.ais.filter;

import dk.tbsalling.ais.tracker.AISTrack;
import dk.tbsalling.ais.tracker.AISTracker;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.ais.messages.DynamicDataReport;
import dk.tbsalling.aismessages.ais.messages.StaticDataReport;

import java.time.Duration;
import java.util.Collection;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * ExpressionFilter is a type of Predicate which can be used to filter AISMessages
 * based on a free-text expression.
 *
 * The filtering is stateful in the sense that vessel-related messages are tracked
 * so that e.g. a vessel's position, course and speed is taken into account even
 * when static messages are processed, and its name, call sign and IMO number even
 * when position messages are processed. To ask about a vessel rather than a message,
 * use a {@link TrackFilter}.
 *
 * An ExpressionFilter cannot be created directly, but is instantiated through
 * the FilterFactory.newExpressionFilter(...) methods.
 *
 * The grammar supports the following fields:
 * - msgid         AIS message type, 1-27
 * - mmsi          the MMSI
 * - mid           the country code in the MMSI (Maritime Identification Digits), e.g. 219
 * - imo           IMO number
 * - type          ship type code, e.g. 35 for military operations
 * - name          ship name
 * - callsign      radio call sign
 * - destination   destination as entered by the crew
 * - sog           speed over ground, knots
 * - cog           course over ground, degrees
 * - lat           latitude, degrees
 * - lng           longitude, degrees
 *
 * The following operators for numbers:
 *    <       less than
 *    <=      less than or equals
 *    =       equals
 *    >=      larger than or equals
 *    >       larger than
 *    !=      not equals
 *    in      in set
 *    not in  not in set
 *
 * The following operators for texts (name, callsign, destination), which are
 * compared without regard to case:
 *    =         equals
 *    !=        not equals
 *    like      matches a pattern, where * is any run of characters and ? is one
 *    not like  does not match a pattern
 *    in        in set
 *    not in    not in set
 *
 * And the following boolean expressions, where not binds tighter than and,
 * which binds tighter than or:
 *    not
 *    and
 *    or
 *    ( )
 *
 * A set is written out, or it is a list which the caller keeps and which is
 * named in the expression:
 *    (1, 2, 3)
 *    ('MAERSK ALFA', 'MAERSK BETA')
 *    list(sanctioned)
 *
 * A comparison with a value which is not known - the name of a vessel which
 * has not told it yet - is false.
 *
 * Example expressions:
 *    "sog>5.0"
 *    "lat>55.0 and lat<56.0 and lng>9.0 and lng<11.0
 *    "msgid in (1, 2, 3, 5)"
 *    "mmsi not in (219001000, 219000000)"
 *    "name like 'MAERSK*' or callsign = 'OWIJ'"
 *    "mid in (219, 220) and type = 35"
 *    "imo in list(sanctioned) and not (sog < 1)"
 *
 * @author Thomas Borg Salling
 * @see FilterFactory
 * @see TrackFilter
 */
class ExpressionFilter implements Predicate<AISMessage> {

    private final Predicate<Subject> filter;

    /** What is known of each vessel. Only its latest reading is needed, so no dynamic history is kept. */
    private final AISTracker tracker;

    /**
     * @param filterExpression the free-text filter expression.
     * @throws IllegalArgumentException if the expression is empty or not valid; the message tells where and why.
     */
    ExpressionFilter(String filterExpression) {
        this(filterExpression, null);
    }

    /**
     * @param filterExpression the free-text filter expression.
     * @param lists            looks up the lists named in the expression; may be null.
     * @throws IllegalArgumentException if the expression is empty or not valid; the message tells where and why.
     */
    ExpressionFilter(String filterExpression, Function<String, ? extends Collection<?>> lists) {
        FilterCompiler.Compiled compiled = FilterCompiler.compile(filterExpression, lists, false);
        filter = compiled.predicate();
        tracker = compiled.usesVesselOrPosition() ? new AISTracker(msg -> true, Duration.ZERO) : null;
    }

    /**
     * Test an incoming aisMessage against the filter expression.
     * The algorithm is stateful, so that previously detected positions and static data
     * for a given mmsi are remembered across messages.
     *
     * @param aisMessage
     * @return true if the aisMessage satisfies the filter expression; false otherwise.
     */
    @Override
    public boolean test(AISMessage aisMessage) {
        AISTrack track = null;
        if (tracker != null && (aisMessage instanceof DynamicDataReport || aisMessage instanceof StaticDataReport)) {
            try {
                tracker.update(aisMessage);
            } catch (RuntimeException e) {
                // A message the tracker cannot follow is still judged by what it carries itself.
            }
            track = tracker.getAisTrack(aisMessage.getSourceMmsi().getMmsi());
        }
        return filter.test(new MessageSubject(aisMessage, track));
    }
}
