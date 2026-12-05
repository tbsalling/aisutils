package dk.tbsalling.ais.filter;

import dk.tbsalling.ais.tracker.AISTrack;
import dk.tbsalling.aismessages.ais.messages.AISMessage;

import java.util.Collection;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * FilterFactory is a factory class which is intended to create different types
 * of AISMessage filters.
 *
 * Currently it supports the creation of ExpressionFilters, which are AISMessage
 * filters based on a grammar of free-text expressions, and DoubletFilters which
 * rejects doublet messages inside a sliding time window.
 *
 * @author Thomas Borg Salling
 * @see ExpressionFilter
 */
public final class FilterFactory {

    /**
     * A filter for messages.
     *
     * @param expression the filter expression; see {@link ExpressionFilter} for the language.
     * @throws IllegalArgumentException if the expression is empty or not valid; the message tells where and why.
     */
    public static Predicate<AISMessage> newExpressionFilter(String expression) {
        return new ExpressionFilter(expression);
    }

    /**
     * A filter for messages, whose expression can refer to lists kept by the caller, as in
     * {@code imo in list(sanctioned)}.
     *
     * @param expression the filter expression; see {@link ExpressionFilter} for the language.
     * @param lists      given the name of a list, returns its values (numbers or texts), or null if there is no
     *                   such list. It is asked every time the filter is tested, so the caller can replace a list
     *                   at any time; hand out a new collection when the content changes.
     * @throws IllegalArgumentException if the expression is empty, not valid or names a list which does not exist.
     */
    public static Predicate<AISMessage> newExpressionFilter(String expression, Function<String, ? extends Collection<?>> lists) {
        return new ExpressionFilter(expression, lists);
    }

    /**
     * A filter for tracks: tells whether a vessel, as the tracker knows it, satisfies the expression.
     *
     * @param expression the filter expression; see {@link ExpressionFilter} for the language. {@code msgid} cannot
     *                   be used, as a track is not a message.
     * @throws IllegalArgumentException if the expression is empty or not valid; the message tells where and why.
     */
    public static Predicate<AISTrack> newTrackFilter(String expression) {
        return new TrackFilter(expression, null);
    }

    /**
     * A filter for tracks, whose expression can refer to lists kept by the caller.
     *
     * @param expression the filter expression; see {@link ExpressionFilter} for the language.
     * @param lists      see {@link #newExpressionFilter(String, Function)}.
     * @throws IllegalArgumentException if the expression is empty, not valid or names a list which does not exist.
     */
    public static Predicate<AISTrack> newTrackFilter(String expression, Function<String, ? extends Collection<?>> lists) {
        return new TrackFilter(expression, lists);
    }

    public static Predicate<AISMessage> newDoubletFilter() {
        return new DoubletFilter();
    }

    public static Predicate<AISMessage> newDoubletFilter(long duration, TimeUnit unit) {
        return new DoubletFilter(duration, unit);
    }

}
