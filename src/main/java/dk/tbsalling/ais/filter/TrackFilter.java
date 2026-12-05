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

import java.util.Collection;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * TrackFilter is a Predicate which tells whether a track, that is a vessel as the
 * {@link dk.tbsalling.ais.tracker.AISTracker} knows it, satisfies a free-text expression.
 *
 * It speaks the same language as {@link ExpressionFilter}, except that {@code msgid} cannot
 * be used: a track is not a message. Everything is read from the track it is shown, and
 * nothing is remembered between tests, so the same track always gets the same answer, and a
 * track can be tested again whenever it has changed.
 *
 * A TrackFilter cannot be created directly, but is instantiated through
 * the FilterFactory.newTrackFilter(...) methods.
 *
 * @author Thomas Borg Salling
 * @see FilterFactory
 * @see ExpressionFilter
 */
class TrackFilter implements Predicate<AISTrack> {

    private final Predicate<Subject> filter;

    /**
     * @param filterExpression the free-text filter expression.
     * @param lists            looks up the lists named in the expression; may be null.
     * @throws IllegalArgumentException if the expression is empty or not valid; the message tells where and why.
     */
    TrackFilter(String filterExpression, Function<String, ? extends Collection<?>> lists) {
        filter = FilterCompiler.compile(filterExpression, lists, true).predicate();
    }

    /**
     * @param track the track to test.
     * @return true if the track satisfies the filter expression; false otherwise, also for null.
     */
    @Override
    public boolean test(AISTrack track) {
        return track != null && filter.test(new TrackSubject(track));
    }
}
