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

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Parses a filter expression and turns it into a predicate. Shared by the filter for
 * messages and the filter for tracks, so that both speak exactly the same language.
 */
final class FilterCompiler {

    /** @param usesVesselOrPosition true if the expression asks for more than message type and MMSI. */
    record Compiled(Predicate<Subject> predicate, boolean usesVesselOrPosition) {
    }

    private FilterCompiler() {
    }

    /**
     * @param filterExpression the free-text filter expression.
     * @param lists            looks up the lists named in the expression; may be null.
     * @param forTracks        true to compile for tracks, where msgid has no meaning.
     * @throws IllegalArgumentException if the expression is empty or not valid; the message tells where and why.
     */
    static Compiled compile(String filterExpression, Function<String, ? extends Collection<?>> lists, boolean forTracks) {
        if (filterExpression == null || filterExpression.isBlank())
            throw new IllegalArgumentException("Filter expression is empty.");

        List<String> syntaxErrors = new ArrayList<>();
        BaseErrorListener errorCollector = new BaseErrorListener() {
            @Override
            public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int charPositionInLine, String msg, RecognitionException e) {
                syntaxErrors.add("position " + charPositionInLine + ": " + msg);
            }
        };

        // Collect syntax errors rather than have ANTLR print them on stderr
        AisFilterLexer lexer = new AisFilterLexer(CharStreams.fromString(filterExpression));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errorCollector);

        AisFilterParser parser = new AisFilterParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errorCollector);

        // Parse the whole input: the 'filter' rule ends with EOF, so trailing text is an error
        AisFilterParser.FilterContext parseTree = parser.filter();

        if (!syntaxErrors.isEmpty())
            throw new IllegalArgumentException("Invalid filter expression \"" + filterExpression + "\": " + String.join("; ", syntaxErrors));

        FilterExpressionVisitor visitor = new FilterExpressionVisitor(lists, forTracks);
        Predicate<Subject> predicate;
        try {
            predicate = visitor.visit(parseTree.filterExpression());
        } catch (FilterExpressionVisitor.Unusable unusable) {
            throw new IllegalArgumentException("Invalid filter expression \"" + filterExpression + "\": position " + unusable.position + ": " + unusable.getMessage());
        }

        if (predicate == null)
            throw new IllegalArgumentException("Invalid filter expression \"" + filterExpression + "\".");

        return new Compiled(predicate, visitor.usesVesselOrPosition());
    }
}
