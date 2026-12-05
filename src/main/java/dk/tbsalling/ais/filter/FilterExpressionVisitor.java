package dk.tbsalling.ais.filter;

import com.google.common.collect.Lists;
import dk.tbsalling.ais.tracker.AISTrack;
import dk.tbsalling.ais.tracker.AISTracker;
import dk.tbsalling.aismessages.ais.messages.AISMessage;
import dk.tbsalling.aismessages.ais.messages.DynamicDataReport;
import dk.tbsalling.aismessages.ais.messages.StaticDataReport;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;

/**
 * This class is mainly an internal helper class implementing the ExpressionFilter
 * functionality by the help of ANTLRv4.
 *
 * @author Thomas Borg Salling
 */
class FilterExpressionVisitor extends AisFilterBaseVisitor<Predicate<AISMessage>> {

    /** Only the latest reading of each vessel is needed, so no dynamic history is kept. */
    private final AISTracker tracker = new AISTracker(msg -> true, Duration.ZERO);

    @Override
    public Predicate<AISMessage> visitAndOr(AisFilterParser.AndOrContext ctx) {
        Predicate<AISMessage> left = computePredicate(ctx.left);
        Predicate<AISMessage> right = computePredicate(ctx.right);

        if (ctx.AND() != null && !ctx.AND().isEmpty())
            return left.and(right);
        else if (ctx.OR() != null && !ctx.OR().isEmpty())
            return left.or(right);
        else
            throw new IllegalStateException("Unknown operator: " + ctx.op.getText());
    }

    @Override
    public Predicate<AISMessage> visitMsgid(AisFilterParser.MsgidContext ctx) {
        ToIntFunction<AISMessage> lhs = aisMessage -> aisMessage.getMessageType().getCode();
        AisFilterParser.CompareToContext compareToOperator = ctx.compareTo();
        int rhs = Integer.valueOf(ctx.INT().getText());
        return createCompareToInt(lhs, compareToOperator, rhs);
    }

    @Override
    public Predicate<AISMessage> visitMsgidInList(AisFilterParser.MsgidInListContext ctx) {
        ArrayList<Integer> msgIDList = Lists.newArrayList();
        List<TerminalNode> msgIds = ctx.intList().INT();
        msgIds.forEach(msgId -> msgIDList.add(Integer.valueOf(msgId.getText())));

        return ctx.in() != null ? msg -> msgIDList.contains(msg.getMessageType().getCode()) : msg -> !msgIDList.contains(msg.getMessageType().getCode());
    }

    @Override
    public Predicate<AISMessage> visitMmsi(AisFilterParser.MmsiContext ctx)  {
        ToIntFunction<AISMessage> lhs = aisMessage -> aisMessage.getSourceMmsi().getMmsi();
        AisFilterParser.CompareToContext compareToOperator = ctx.compareTo();
        int mmsi = Integer.valueOf(ctx.INT().getText());
        return createCompareToInt(lhs, compareToOperator, mmsi);
    }

    @Override
    public Predicate<AISMessage> visitMmsiInList(AisFilterParser.MmsiInListContext ctx) {
        ArrayList<Integer> mmsiList = Lists.newArrayList();
        List<TerminalNode> mmsis = ctx.intList().INT();
        mmsis.forEach(mmsi -> mmsiList.add(Integer.valueOf(mmsi.getText())));

        return ctx.in() != null ? msg -> mmsiList.contains(msg.getSourceMmsi().getMmsi()) : msg -> !mmsiList.contains(msg.getSourceMmsi().getMmsi());
    }

    @Override
    public Predicate<AISMessage> visitSogCog(AisFilterParser.SogCogContext ctx) {
        AisFilterParser.CompareToContext compareToOperator = ctx.compareTo();

        ToDoubleFunction<AISMessage> lhs = extractDoubleFromAisMessageOrAisTrack(
            aisMessage -> (double) (ctx.SOG() != null
                ? ((DynamicDataReport) aisMessage).getSpeedOverGround()
                : ((DynamicDataReport) aisMessage).getCourseOverGround()),
            aisTrack -> {
                Float value = ctx.SOG() != null ? aisTrack.getSpeedOverGround() : aisTrack.getCourseOverGround();
                return value == null ? Double.NaN : value.doubleValue();
            }
        );
        if (ctx.FLOAT() != null) {
            double rhs = Double.valueOf(ctx.FLOAT().getText());
            return createCompareToDouble(lhs, compareToOperator, rhs);
        } else {
            int rhs = Integer.valueOf(ctx.INT().getText());
            return createCompareToDouble(message -> {
                double value = lhs.applyAsDouble(message);
                return Double.isNaN(value) ? Double.NaN : (int) value;
            }, compareToOperator, rhs);
        }
    }

    @Override
    public Predicate<AISMessage> visitLatLng(AisFilterParser.LatLngContext ctx) {
        ToDoubleFunction<AISMessage> lhs = extractDoubleFromAisMessageOrAisTrack(
            aisMessage -> {
                if (ctx.LAT() != null)
                    return Double.valueOf(((DynamicDataReport) aisMessage).getLatitude());
                else
                    return Double.valueOf(((DynamicDataReport) aisMessage).getLongitude());
            },
            aisTrack -> {
                Double value;
                if (ctx.LAT() != null)
                    value = aisTrack.getLatitude();
                else
                    value = aisTrack.getLongitude();
                return value == null ? Double.NaN : value;
            }
        );

        AisFilterParser.CompareToContext compareToOperator = ctx.compareTo();

        double rhs = Double.valueOf((ctx.FLOAT() != null ? ctx.FLOAT() : ctx.INT()).getText());

        return createCompareToDouble(lhs, compareToOperator, rhs);
    }

    private ToDoubleFunction<AISMessage> extractDoubleFromAisMessageOrAisTrack(Function<AISMessage, Double> extractDoubleFromAisMessage, Function<AISTrack, Double> extractDoubleFromAisTrack) {
        return aisMessage -> {
            if (aisMessage instanceof DynamicDataReport) {
                tracker.update(aisMessage);
                return extractDoubleFromAisMessage.apply(aisMessage);
            } else if (aisMessage instanceof StaticDataReport) {
                tracker.update(aisMessage);
                AISTrack aisTrack = tracker.getAisTrack(aisMessage.getSourceMmsi().getMmsi());
                return extractDoubleFromAisTrack.apply(aisTrack);
            } else {
                return Double.NaN;
            }
        };
    }

    private Predicate<AISMessage> computePredicate(AisFilterParser.FilterExpressionContext ctx) {
        return visit(ctx);
    }

    private Predicate<AISMessage> createCompareToInt(ToIntFunction<AISMessage> lhs, AisFilterParser.CompareToContext compareToOperator, int rhs) {
        if (compareToOperator.eq() != null)
            return aisMessage -> lhs.applyAsInt(aisMessage) == rhs;
        else if (compareToOperator.neq() != null)
            return aisMessage -> lhs.applyAsInt(aisMessage) != rhs;
        else if (compareToOperator.lt() != null)
            return aisMessage -> lhs.applyAsInt(aisMessage) < rhs;
        else if (compareToOperator.lte() != null)
            return aisMessage -> lhs.applyAsInt(aisMessage) <= rhs;
        else if (compareToOperator.gte() != null)
            return aisMessage -> lhs.applyAsInt(aisMessage) >= rhs;
        else if (compareToOperator.gt() != null)
            return aisMessage -> lhs.applyAsInt(aisMessage) > rhs;
        else
            throw new IllegalStateException("Unknown comparison operator: " + compareToOperator.getText());
    }

    private Predicate<AISMessage> createCompareToDouble(ToDoubleFunction<AISMessage> lhs, AisFilterParser.CompareToContext compareToOperator, double rhs) {
        if (compareToOperator.eq() == null && compareToOperator.neq() == null
            && compareToOperator.lt() == null && compareToOperator.lte() == null
            && compareToOperator.gte() == null && compareToOperator.gt() == null)
            throw new IllegalStateException("Unknown comparison operator: " + compareToOperator.getText());

        return aisMessage -> {
            double value = lhs.applyAsDouble(aisMessage);
            if (Double.isNaN(value))
                return false;
            if (compareToOperator.eq() != null)
                return Math.abs(value - rhs) < 10e-6;
            if (compareToOperator.neq() != null)
                return value != rhs;
            if (compareToOperator.lt() != null)
                return value < rhs;
            if (compareToOperator.lte() != null)
                return value <= rhs;
            if (compareToOperator.gte() != null)
                return value >= rhs;
            return value > rhs;
        };
    }
}
