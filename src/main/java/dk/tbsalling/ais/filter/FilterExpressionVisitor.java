package dk.tbsalling.ais.filter;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * This class is mainly an internal helper class turning a parsed filter expression into a
 * predicate, by the help of ANTLRv4. The predicate tests a {@link Subject}, so the same
 * expression can judge messages and tracks alike.
 *
 * @author Thomas Borg Salling
 */
class FilterExpressionVisitor extends AisFilterBaseVisitor<Predicate<Subject>> {

    /** Thrown for an expression that parses but cannot be used; carries where in the text. */
    static final class Unusable extends RuntimeException {
        final int position;

        Unusable(Token where, String message) {
            super(message);
            this.position = where == null ? 0 : where.getCharPositionInLine();
        }
    }

    private final Function<String, ? extends Collection<?>> lists;
    private final boolean forTracks;
    private boolean usesVesselOrPosition;

    /**
     * @param lists     looks up a named list, as in {@code list(name)}; null when the caller has none.
     * @param forTracks true when the predicate is to judge tracks, which have no message type.
     */
    FilterExpressionVisitor(Function<String, ? extends Collection<?>> lists, boolean forTracks) {
        this.lists = lists;
        this.forTracks = forTracks;
    }

    /** @return true if the expression asks for anything beyond the message's own type and MMSI. */
    boolean usesVesselOrPosition() {
        return usesVesselOrPosition;
    }

    // ---- structure ----

    @Override
    public Predicate<Subject> visitParens(AisFilterParser.ParensContext ctx) {
        return visit(ctx.filterExpression());
    }

    @Override
    public Predicate<Subject> visitNot(AisFilterParser.NotContext ctx) {
        return visit(ctx.filterExpression()).negate();
    }

    @Override
    public Predicate<Subject> visitAnd(AisFilterParser.AndContext ctx) {
        return visit(ctx.left).and(visit(ctx.right));
    }

    @Override
    public Predicate<Subject> visitOr(AisFilterParser.OrContext ctx) {
        return visit(ctx.left).or(visit(ctx.right));
    }

    // ---- message type and MMSI ----

    @Override
    public Predicate<Subject> visitMsgid(AisFilterParser.MsgidContext ctx) {
        requireMessages(ctx);
        return compareInt(Subject::msgid, ctx.compareTo(), parseInt(ctx.INT()));
    }

    @Override
    public Predicate<Subject> visitMsgidInList(AisFilterParser.MsgidInListContext ctx) {
        requireMessages(ctx);
        return inNumbers(subject -> subject.msgid() == null ? null : subject.msgid().longValue(), ctx.intSet(), ctx.in() != null);
    }

    private void requireMessages(ParserRuleContext ctx) {
        if (forTracks)
            throw new Unusable(ctx.getStart(), "msgid cannot be used on tracks: a track is a vessel, not a message");
    }

    @Override
    public Predicate<Subject> visitMmsi(AisFilterParser.MmsiContext ctx) {
        int rhs = parseInt(ctx.INT());
        return compareInt(subject -> (int) subject.mmsi(), ctx.compareTo(), rhs);
    }

    @Override
    public Predicate<Subject> visitMmsiInList(AisFilterParser.MmsiInListContext ctx) {
        return inNumbers(Subject::mmsi, ctx.intSet(), ctx.in() != null);
    }

    // ---- position ----

    @Override
    public Predicate<Subject> visitSogCog(AisFilterParser.SogCogContext ctx) {
        usesVesselOrPosition = true;
        Function<Subject, Double> lhs = ctx.SOG() != null ? Subject::sog : Subject::cog;
        if (ctx.FLOAT() != null)
            return compareDouble(lhs, ctx.compareTo(), Double.parseDouble(ctx.FLOAT().getText()));
        // Compared with a whole number, speed and course are taken as whole numbers too.
        int rhs = parseInt(ctx.INT());
        return compareDouble(subject -> {
            Double value = lhs.apply(subject);
            return value == null || value.isNaN() ? null : (double) (int) value.doubleValue();
        }, ctx.compareTo(), rhs);
    }

    @Override
    public Predicate<Subject> visitLatLng(AisFilterParser.LatLngContext ctx) {
        usesVesselOrPosition = true;
        Function<Subject, Double> lhs = ctx.LAT() != null ? Subject::lat : Subject::lng;
        double rhs = Double.parseDouble((ctx.FLOAT() != null ? ctx.FLOAT() : ctx.INT()).getText());
        return compareDouble(lhs, ctx.compareTo(), rhs);
    }

    // ---- vessel ----

    @Override
    public Predicate<Subject> visitVesselNumber(AisFilterParser.VesselNumberContext ctx) {
        return compareInt(vesselNumber(ctx.IMO(), ctx.MID()), ctx.compareTo(), parseInt(ctx.INT()));
    }

    @Override
    public Predicate<Subject> visitVesselNumberInList(AisFilterParser.VesselNumberInListContext ctx) {
        Function<Subject, Integer> lhs = vesselNumber(ctx.IMO(), ctx.MID());
        return inNumbers(subject -> {
            Integer value = lhs.apply(subject);
            return value == null ? null : value.longValue();
        }, ctx.intSet(), ctx.in() != null);
    }

    private Function<Subject, Integer> vesselNumber(TerminalNode imo, TerminalNode mid) {
        if (mid != null)
            return subject -> Mid.of(subject.mmsi());
        usesVesselOrPosition = true;
        return imo != null ? Subject::imo : Subject::type;
    }

    @Override
    public Predicate<Subject> visitVesselText(AisFilterParser.VesselTextContext ctx) {
        Function<Subject, String> lhs = vesselText(ctx.NAME(), ctx.CALLSIGN());
        String rhs = normalise(unquote(ctx.STRING()));
        boolean equal = ctx.eq() != null;
        return subject -> {
            String value = normalise(lhs.apply(subject));
            return value != null && value.equals(rhs) == equal;
        };
    }

    @Override
    public Predicate<Subject> visitVesselTextLike(AisFilterParser.VesselTextLikeContext ctx) {
        Function<Subject, String> lhs = vesselText(ctx.NAME(), ctx.CALLSIGN());
        Pattern pattern = wildcard(normalise(unquote(ctx.STRING())));
        boolean like = ctx.like() != null;
        return subject -> {
            String value = normalise(lhs.apply(subject));
            return value != null && pattern.matcher(value).matches() == like;
        };
    }

    @Override
    public Predicate<Subject> visitVesselTextInList(AisFilterParser.VesselTextInListContext ctx) {
        Function<Subject, String> lhs = vesselText(ctx.NAME(), ctx.CALLSIGN());
        boolean in = ctx.in() != null;
        AisFilterParser.StringSetContext set = ctx.stringSet();
        if (set.namedList() != null) {
            NamedList list = namedList(set.namedList());
            return subject -> {
                String value = normalise(lhs.apply(subject));
                return value != null && list.texts().contains(value) == in;
            };
        }
        Set<String> texts = new HashSet<>();
        set.stringList().STRING().forEach(text -> texts.add(normalise(unquote(text))));
        return subject -> {
            String value = normalise(lhs.apply(subject));
            return value != null && texts.contains(value) == in;
        };
    }

    private Function<Subject, String> vesselText(TerminalNode name, TerminalNode callsign) {
        usesVesselOrPosition = true;
        return name != null ? Subject::name : callsign != null ? Subject::callsign : Subject::destination;
    }

    // ---- lists ----

    /** A list the caller keeps. Asked for at every test, so that a refreshed list takes effect. */
    private final class NamedList {
        private final String name;
        private Collection<?> seen;
        private Set<Long> numbers = Set.of();
        private Set<String> texts = Set.of();

        NamedList(String name) {
            this.name = name;
        }

        Set<Long> numbers() {
            refresh();
            return numbers;
        }

        Set<String> texts() {
            refresh();
            return texts;
        }

        /** The caller's collection is read again only when it hands out another one. */
        private synchronized void refresh() {
            Collection<?> current = lists.apply(name);
            if (current == seen)
                return;
            Set<Long> newNumbers = new HashSet<>();
            Set<String> newTexts = new HashSet<>();
            if (current != null) {
                for (Object value : current) {
                    if (value == null)
                        continue;
                    String text = normalise(value.toString());
                    if (text == null)
                        continue;
                    newTexts.add(text);
                    if (value instanceof Number number) {
                        newNumbers.add(number.longValue());
                    } else {
                        try {
                            newNumbers.add(Long.parseLong(text));
                        } catch (NumberFormatException e) {
                            // Not a number: it can still match a text field.
                        }
                    }
                }
            }
            numbers = newNumbers;
            texts = newTexts;
            seen = current;
        }
    }

    private NamedList namedList(AisFilterParser.NamedListContext ctx) {
        String name = ctx.ID() != null ? ctx.ID().getText() : unquote(ctx.STRING());
        if (lists == null || lists.apply(name) == null)
            throw new Unusable(ctx.getStart(), "there is no list named '" + name + "'");
        return new NamedList(name);
    }

    private Predicate<Subject> inNumbers(Function<Subject, Long> lhs, AisFilterParser.IntSetContext set, boolean in) {
        if (set.namedList() != null) {
            NamedList list = namedList(set.namedList());
            return subject -> {
                Long value = lhs.apply(subject);
                return value != null && list.numbers().contains(value) == in;
            };
        }
        Set<Long> numbers = new HashSet<>();
        List<TerminalNode> literals = set.intList().INT();
        literals.forEach(literal -> numbers.add((long) parseInt(literal)));
        return subject -> {
            Long value = lhs.apply(subject);
            return value != null && numbers.contains(value) == in;
        };
    }

    // ---- comparisons ----

    private static Predicate<Subject> compareInt(Function<Subject, Integer> lhs, AisFilterParser.CompareToContext operator, int rhs) {
        if (operator.eq() != null)
            return subject -> { Integer value = lhs.apply(subject); return value != null && value == rhs; };
        else if (operator.neq() != null)
            return subject -> { Integer value = lhs.apply(subject); return value != null && value != rhs; };
        else if (operator.lt() != null)
            return subject -> { Integer value = lhs.apply(subject); return value != null && value < rhs; };
        else if (operator.lte() != null)
            return subject -> { Integer value = lhs.apply(subject); return value != null && value <= rhs; };
        else if (operator.gte() != null)
            return subject -> { Integer value = lhs.apply(subject); return value != null && value >= rhs; };
        else if (operator.gt() != null)
            return subject -> { Integer value = lhs.apply(subject); return value != null && value > rhs; };
        else
            throw new IllegalStateException("Unknown comparison operator: " + operator.getText());
    }

    private static Predicate<Subject> compareDouble(Function<Subject, Double> lhs, AisFilterParser.CompareToContext operator, double rhs) {
        if (operator.eq() == null && operator.neq() == null
            && operator.lt() == null && operator.lte() == null
            && operator.gte() == null && operator.gt() == null)
            throw new IllegalStateException("Unknown comparison operator: " + operator.getText());

        return subject -> {
            Double known = lhs.apply(subject);
            if (known == null || known.isNaN())
                return false;
            double value = known;
            if (operator.eq() != null)
                return Math.abs(value - rhs) < 10e-6;
            if (operator.neq() != null)
                return value != rhs;
            if (operator.lt() != null)
                return value < rhs;
            if (operator.lte() != null)
                return value <= rhs;
            if (operator.gte() != null)
                return value >= rhs;
            return value > rhs;
        };
    }

    // ---- text ----

    private int parseInt(TerminalNode literal) {
        try {
            return Integer.parseInt(literal.getText());
        } catch (NumberFormatException e) {
            throw new Unusable(literal.getSymbol(), "'" + literal.getText() + "' is too large a number");
        }
    }

    private static String unquote(TerminalNode literal) {
        String text = literal.getText();
        char quote = text.charAt(0);
        return text.substring(1, text.length() - 1).replace("\\" + quote, String.valueOf(quote)).replace("\\\\", "\\");
    }

    /** Texts are compared without regard to case and without the padding AIS adds. */
    static String normalise(String text) {
        if (text == null)
            return null;
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '@' || Character.isWhitespace(text.charAt(end - 1))))
            end--;
        int start = 0;
        while (start < end && Character.isWhitespace(text.charAt(start)))
            start++;
        return start == end ? null : text.substring(start, end).toUpperCase(Locale.ROOT);
    }

    /** {@code *} stands for any run of characters, {@code ?} for exactly one. */
    private static Pattern wildcard(String text) {
        StringBuilder regex = new StringBuilder();
        if (text != null) {
            for (char c : text.toCharArray()) {
                if (c == '*')
                    regex.append(".*");
                else if (c == '?')
                    regex.append('.');
                else
                    regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(regex.toString(), Pattern.DOTALL);
    }
}
