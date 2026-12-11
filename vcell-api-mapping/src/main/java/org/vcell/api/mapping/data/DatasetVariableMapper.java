package org.vcell.api.mapping.data;

import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.VariableKind;

import cbit.vcell.math.Variable.Domain;
import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.AnnotatedFunction.FunctionCategory;

/**
 * Maps one dataset variable between the wire ({@link DatasetVariable}) and the domain: the
 * {@link DataIdentifier} that {@code getDataIdentifiers} answers (RPC D1) and, for a function, the
 * {@link AnnotatedFunction} that {@code getFunctions} answers (RPC D3) (docs/api-v2-dataset-metadata-design.md
 * §2.2, §2.3).
 *
 * <p>A function's {@code kind} is the type D1 answers. D1 resolves a function whose stored type is unknown through
 * the field data it reads (DSI:2050-2056), D3 does not; such a function maps back to an {@link AnnotatedFunction}
 * with D1's resolved type.
 */
public final class DatasetVariableMapper {

    private DatasetVariableMapper() {
    }

    // ------------------------------------------------------------------ enums

    /**
     * Domain to wire: the kind of a variable type. {@link VariableType#UNKNOWN} (a function whose type could not
     * be determined) is {@link VariableKind#UNDETERMINED}; volume and membrane particle types are the volume and
     * membrane kinds, as {@link VariableType} itself counts them.
     *
     * @throws IllegalArgumentException for a null type
     */
    public static VariableKind kindOf(VariableType type) {
        if (type == null) {
            throw new IllegalArgumentException("a dataset variable needs a type");
        }
        if (type.equals(VariableType.VOLUME)) return VariableKind.VOLUME;
        if (type.equals(VariableType.MEMBRANE)) return VariableKind.MEMBRANE;
        if (type.equals(VariableType.CONTOUR)) return VariableKind.CONTOUR;
        if (type.equals(VariableType.VOLUME_REGION)) return VariableKind.VOLUME_REGION;
        if (type.equals(VariableType.MEMBRANE_REGION)) return VariableKind.MEMBRANE_REGION;
        if (type.equals(VariableType.CONTOUR_REGION)) return VariableKind.CONTOUR_REGION;
        if (type.equals(VariableType.NONSPATIAL)) return VariableKind.NONSPATIAL;
        if (type.equals(VariableType.POINT_VARIABLE)) return VariableKind.POINT;
        if (type.equals(VariableType.POSTPROCESSING)) return VariableKind.POST_PROCESSING;
        if (type.equals(VariableType.UNKNOWN)) return VariableKind.UNDETERMINED;
        throw new IllegalArgumentException("unexpected variable type " + type.getTypeName());
    }

    /**
     * Wire to domain: the variable type of a kind. A kind this client does not know ({@link VariableKind#UNKNOWN})
     * is {@link VariableType#UNKNOWN}, as {@link VariableKind#UNDETERMINED} is: the viewers already handle a
     * variable whose type is unknown.
     */
    public static VariableType toVariableType(VariableKind kind) {
        if (kind == null) {
            throw new IllegalArgumentException("a dataset variable needs a kind");
        }
        return switch (kind) {
            case VOLUME -> VariableType.VOLUME;
            case MEMBRANE -> VariableType.MEMBRANE;
            case CONTOUR -> VariableType.CONTOUR;
            case VOLUME_REGION -> VariableType.VOLUME_REGION;
            case MEMBRANE_REGION -> VariableType.MEMBRANE_REGION;
            case CONTOUR_REGION -> VariableType.CONTOUR_REGION;
            case NONSPATIAL -> VariableType.NONSPATIAL;
            case POINT -> VariableType.POINT_VARIABLE;
            case POST_PROCESSING -> VariableType.POSTPROCESSING;
            case UNDETERMINED, UNKNOWN -> VariableType.UNKNOWN;
        };
    }

    /** Domain to wire: a function's origin. */
    public static FunctionOrigin originOf(FunctionCategory category) {
        if (category == null) {
            throw new IllegalArgumentException("a function needs a category");
        }
        return switch (category) {
            case PREDEFINED -> FunctionOrigin.PREDEFINED;
            case OLDUSERDEFINED -> FunctionOrigin.LEGACY_USER_DEFINED;
            case OUTPUTFUNCTION -> FunctionOrigin.OUTPUT_FUNCTION;
            case POSTPROCESSFUNCTION -> FunctionOrigin.POST_PROCESSING;
        };
    }

    /**
     * Wire to domain: a function's category. An origin this client does not know ({@link FunctionOrigin#UNKNOWN}),
     * or none, is {@link FunctionCategory#PREDEFINED}: a function the solver wrote, which the desktop does not let
     * the user edit or delete.
     */
    public static FunctionCategory toCategory(FunctionOrigin origin) {
        if (origin == null) {
            return FunctionCategory.PREDEFINED;
        }
        return switch (origin) {
            case PREDEFINED, UNKNOWN -> FunctionCategory.PREDEFINED;
            case LEGACY_USER_DEFINED -> FunctionCategory.OLDUSERDEFINED;
            case OUTPUT_FUNCTION -> FunctionCategory.OUTPUTFUNCTION;
            case POST_PROCESSING -> FunctionCategory.POSTPROCESSFUNCTION;
        };
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire: one entry of D1, with, when it is a function, the D3 function of the same name.
     *
     * @param identifier the entry of D1
     * @param function   the D3 function of the same name; required when {@code identifier} is a function, ignored
     *                   otherwise
     * @throws IllegalArgumentException if {@code identifier} is a function and {@code function} is null or has
     *                                  another name
     */
    public static DatasetVariable toDto(DataIdentifier identifier, AnnotatedFunction function) {
        String name = identifier.getName();
        String displayName = identifier.getDisplayName() == null ? name : identifier.getDisplayName();
        String domain = identifier.getDomain() == null ? null : identifier.getDomain().getName();
        VariableKind kind = kindOf(identifier.getVariableType());
        boolean hidden = !identifier.isVisible();
        if (!identifier.isFunction()) {
            return new DatasetVariable(name, displayName, kind, domain, false, hidden, null, null, null);
        }
        if (function == null || !name.equals(function.getName())) {
            throw new IllegalArgumentException("no stored function for the function identifier " + name);
        }
        String expression = function.getExpression() == null ? null : function.getExpression().infix();
        return new DatasetVariable(name, displayName, kind, domain, true, hidden, expression,
                originOf(function.getFunctionCatogery()), function.getErrorString());
    }

    // ------------------------------------------------------------------ wire to domain

    /** Wire to domain: the D1 entry of a variable or function. */
    public static DataIdentifier toDataIdentifier(DatasetVariable variable) {
        return new DataIdentifier(variable.name(), toVariableType(variable.kind()), toDomain(variable.domain()),
                variable.function(), variable.displayName());
    }

    /**
     * Wire to domain: the D3 function of a function.
     *
     * @throws IllegalArgumentException if {@code variable} is not a function
     * @throws ExpressionException      if its expression does not parse
     */
    public static AnnotatedFunction toFunction(DatasetVariable variable) throws ExpressionException {
        if (!variable.function()) {
            throw new IllegalArgumentException(variable.name() + " is not a function");
        }
        Expression expression = variable.expression() == null ? null : new Expression(variable.expression());
        return new AnnotatedFunction(variable.name(), expression, toDomain(variable.domain()), variable.displayName(),
                variable.error(), toVariableType(variable.kind()), toCategory(variable.functionOrigin()));
    }

    private static Domain toDomain(String name) {
        return name == null ? null : new Domain(name);
    }
}
