package org.vcell.api.mapping.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;

import cbit.vcell.math.Function;
import cbit.vcell.math.InsideVariable;
import cbit.vcell.math.MathFunctionDefinitions;
import cbit.vcell.math.OutsideVariable;
import cbit.vcell.math.ReservedMathSymbolEntries;
import cbit.vcell.math.VariableType;
import cbit.vcell.parser.ASTFuncNode;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.FunctionInvocation;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.SimulationSymbolTable;
import cbit.vcell.solvers.CartesianMesh;

/**
 * The client's own functions of {@code POST …/field-values/query} (docs/api-v2-field-values-mesh-design.md §2.1 #8,
 * §2.6, §4.3, FM-10; plan D-9; build step 7): checked before anything is read, and turned into the dataset's view with
 * them added, so the field read evaluates them as it evaluates the functions stored with the results.
 *
 * <p><b>What a function may reach.</b> An expression is VCell's infix math (the parser builds an arithmetic tree; it
 * has no way to name a class, a file or a URL). Its symbols must be {@code t, x, y, z}, the dataset's own field
 * variables and stored functions (as {@code info} lists them), their {@code _INSIDE}/{@code _OUTSIDE} values, or the
 * request's other functions. Its function calls must be the parser's built-in math functions or the
 * spatial ones the desktop's output functions use ({@code vcRegionVolume}, {@code vcRegionArea}, {@code normalX},
 * {@code normalY}, {@code vcGrad}). <b>Field-data functions ({@code vcField}, {@code field}) written in the request are
 * refused</b>, in any of its functions: they would name another dataset, a field data set of the results' owner, which
 * only the owner and admins may read (DM-17). A function stored with the results that reads field data may be used
 * (decision A, 2026-12-03): its {@code vcField} enters only through its expansion, so only field data the owner's own
 * stored functions reference is reachable, read as {@code GET …/field-values} reads that stored function.
 *
 * <p><b>What a request may cost</b> (§4.3 row "#8 body", and P-5's "limits on length, number of arguments and cost"):
 * at most {@value #MAX_FUNCTIONS} functions in a body of at most {@value #MAX_BODY_BYTES} bytes (design §2.6,
 * {@code too-many}); each evaluated expression, after the functions it uses are substituted (as
 * {@code SimulationData.simplifyFunction} substitutes them), at most {@value #MAX_NODES} operations and
 * {@value #MAX_DEPTH} levels deep ({@code too-many}: substitution can double a function's size at every level, and
 * evaluation recurses once per level); and the evaluation's work, operations × values, within
 * {@code vcell.api.data.function-max-work}, which the field reader checks against the mesh before any block is read.
 * Memory is the field read's reservation (§4.3: k + 1 arrays for a function of k arguments).
 */
public final class ClientFunctions {

    /** The most functions in one query (design §4.3, FM-10). */
    public static final int MAX_FUNCTIONS = 50;

    /** The largest query body, in bytes (design §4.3, FM-10). */
    public static final int MAX_BODY_BYTES = 64 * 1024;

    /** The most operations (tree nodes) an evaluated expression may have, its functions substituted. */
    public static final int MAX_NODES = 10_000;

    /** The deepest an evaluated expression may be, its functions substituted: evaluation recurses once per level. */
    public static final int MAX_DEPTH = 250;

    /** {@code validation-failed} codes of a query (design §2.6). */
    public static final String EXPRESSION_REJECTED = org.vcell.api.dto.problem.FieldError.EXPRESSION_REJECTED;
    public static final String TOO_MANY = org.vcell.api.dto.problem.FieldError.TOO_MANY;

    /** Body fields. */
    public static final String VARIABLE = "variable";
    public static final String TIME_INDEX = "timeIndex";
    public static final String SUBDOMAIN = "subdomain";
    public static final String FUNCTIONS = "functions";

    /** A function's name: a VCell identifier. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /** The spatial functions the desktop's output functions may call (MathFunctionDefinitions); not vcField. */
    static final Set<String> ALLOWED_CALLS = Set.of("vcRegionVolume", "vcRegionArea", "normalX", "normalY",
            cbit.vcell.math.GradientFunctionDefinition.FUNCTION_name, MathFunctionDefinitions.FunctionName_grad_old);

    /** The field-data functions, refused with their own message when the request writes them. */
    static final Set<String> FIELD_DATA_CALLS = Set.of(cbit.vcell.math.FieldFunctionDefinition.FUNCTION_name,
            MathFunctionDefinitions.FunctionName_field_old);

    private static final Set<String> SPACE_AND_TIME = Set.of("t", "x", "y", "z");

    private ClientFunctions() {
    }

    // ------------------------------------------------------------------ before resolution

    /**
     * The {@code validation-failed} errors of a query as sent, before anything is resolved or read: {@code required}
     * for a missing {@code variable} or {@code timeIndex}, {@code invalid-value} for an empty {@code subdomain};
     * {@value #TOO_MANY} for more than {@value #MAX_FUNCTIONS} functions; per function, {@code required},
     * {@code invalid-value} (a name that is not an identifier or is reserved, an empty domain, a kind without field
     * values), {@code duplicate} (a name given twice), {@value #EXPRESSION_REJECTED} (an expression that does not
     * parse, or calls a function a request may not call) and {@value #TOO_MANY} (an expression over the size limits on
     * its own). Empty when valid.
     */
    public static List<FieldError> validateQuery(FieldValuesQuery query) {
        List<FieldError> errors = new ArrayList<>();
        if (query == null) {
            errors.add(new FieldError(VARIABLE, FieldError.REQUIRED, "Send the query: variable and timeIndex."));
            return errors;
        }
        if (query.variable() == null || query.variable().isEmpty()) {
            errors.add(new FieldError(VARIABLE, FieldError.REQUIRED,
                    "Name the variable, stored function or one of the functions of the query."));
        }
        if (query.timeIndex() == null) {
            errors.add(new FieldError(TIME_INDEX, FieldError.REQUIRED, "Send the saved time's index into the dataset's info.times."));
        }
        if (query.subdomain() != null && query.subdomain().isEmpty()) {
            errors.add(new FieldError(SUBDOMAIN, FieldError.INVALID_VALUE, "Leave subdomain out for the whole mesh instead of sending it empty."));
        }
        errors.addAll(validateFunctions(query.functions()));
        return errors;
    }

    /**
     * The {@code validation-failed} errors of a query's functions as sent, before anything is resolved or read (the
     * functions part of {@link #validateQuery}, shared by every query that defines functions: the time-series design's
     * {@code time-series}, {@code region-statistics} and {@code line-scan} queries). Empty when valid or absent.
     */
    public static List<FieldError> validateFunctions(List<FunctionDefinition> functionsOrNull) {
        List<FieldError> errors = new ArrayList<>();
        List<FunctionDefinition> functions = functionsOrNull == null ? List.of() : functionsOrNull;
        if (functions.size() > MAX_FUNCTIONS) {
            errors.add(new FieldError(FUNCTIONS, TOO_MANY, "A query may define at most " + MAX_FUNCTIONS
                    + " functions; it defines " + functions.size() + "."));
            return errors;
        }
        Set<String> names = new java.util.HashSet<>();
        for (int i = 0; i < functions.size(); i++) {
            FunctionDefinition f = functions.get(i);
            String at = FUNCTIONS + "[" + i + "]";
            if (f == null) {
                errors.add(new FieldError(at, FieldError.REQUIRED, "A function is an object with a name and an expression, not null."));
                continue;
            }
            String nameError = nameError(f.name());
            if (f.name() == null || f.name().isEmpty()) {
                errors.add(new FieldError(at + ".name", FieldError.REQUIRED, "Name the function."));
            } else if (nameError != null) {
                errors.add(new FieldError(at + ".name", FieldError.INVALID_VALUE, nameError));
            } else if (!names.add(f.name())) {
                errors.add(new FieldError(at + ".name", FieldError.DUPLICATE, "'" + f.name() + "' is defined more than once."));
            }
            if (f.expression() == null || f.expression().isBlank()) {
                errors.add(new FieldError(at + ".expression", FieldError.REQUIRED, "Send the function's expression."));
            } else {
                Parsed parsed = parse(f.expression());
                FieldError e = parsed.error(at + ".expression");
                if (e != null) {
                    errors.add(e);
                } else if (parsed.shape.nodes > MAX_NODES || parsed.shape.depth > MAX_DEPTH) {
                    errors.add(tooComplex(at + ".expression", f.name(), parsed.shape));
                }
            }
            if (f.domain() != null && f.domain().isEmpty()) {
                errors.add(new FieldError(at + ".domain", FieldError.INVALID_VALUE, "Leave domain out for a function "
                        + "defined everywhere instead of sending it empty."));
            }
            if (f.kind() != null && !FieldValuesMapper.FIELD_KINDS.contains(f.kind())) {
                errors.add(new FieldError(at + ".kind", FieldError.INVALID_VALUE, "A function's kind is volume, "
                        + "membrane, volume-region or membrane-region."));
            }
        }
        return errors;
    }

    /** Why {@code name} cannot name a function; null when it can (or is null: checked as required). */
    private static String nameError(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        if (!NAME.matcher(name).matches()) {
            return "A function's name has letters, digits and underscores only, and does not start with a digit.";
        }
        // also the names evaluation substitutes for region sizes and normals (vcRegionVolume_cyt, normalX), which a
        // function of that name would otherwise stand in for
        if (SPACE_AND_TIME.contains(name) || ReservedMathSymbolEntries.getEntry(name, true) != null || isBuiltIn(name)
                || ALLOWED_CALLS.contains(name) || FIELD_DATA_CALLS.contains(name) || name.startsWith("vcRegion")) {
            return "'" + name + "' is a reserved name.";
        }
        if (name.endsWith(InsideVariable.INSIDE_VARIABLE_SUFFIX) || name.endsWith(OutsideVariable.OUTSIDE_VARIABLE_SUFFIX)) {
            return "A name ending in " + InsideVariable.INSIDE_VARIABLE_SUFFIX + " or "
                    + OutsideVariable.OUTSIDE_VARIABLE_SUFFIX + " names a variable's values beside a membrane.";
        }
        return null;
    }

    private static boolean isBuiltIn(String name) {
        for (ASTFuncNode.FunctionType t : ASTFuncNode.FunctionType.values()) {
            if (t != ASTFuncNode.FunctionType.USERDEFINED && t.getName().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /** The error of the body over {@value #MAX_BODY_BYTES} bytes, sent with {@code 413 request-too-large} (CD-106). */
    public static FieldError bodyTooLarge(long bytes) {
        return new FieldError("body", TOO_MANY, "The query body is " + (bytes < 0 ? "larger than " + MAX_BODY_BYTES
                : bytes) + " bytes; it may be at most " + MAX_BODY_BYTES + ".");
    }

    // ------------------------------------------------------------------ expressions

    /** An expression's size: its operations (tree nodes) and depth, read from its canonical infix form. */
    record Shape(long nodes, long depth) {
    }

    /** An expression parsed, or why it was not. */
    private static final class Parsed {
        final Expression expression;
        final String canonical;
        final Shape shape;
        final String rejected;

        Parsed(Expression expression, String canonical, Shape shape, String rejected) {
            this.expression = expression;
            this.canonical = canonical;
            this.shape = shape;
            this.rejected = rejected;
        }

        FieldError error(String field) {
            return rejected == null ? null : new FieldError(field, EXPRESSION_REJECTED, rejected);
        }
    }

    /**
     * Parses an expression and checks its calls. A parse that recurses too deep (a few thousand nested parentheses or
     * powers) is refused as not parsing: the parser is recursive descent.
     */
    private static Parsed parse(String text) {
        Expression exp;
        String canonical;
        try {
            exp = new Expression(text);
            canonical = exp.infix();
        } catch (StackOverflowError e) {
            return new Parsed(null, null, null, "The expression is nested too deeply to be read.");
        } catch (Exception | Error e) {
            if (e instanceof VirtualMachineError vme && !(e instanceof StackOverflowError)) {
                throw vme;
            }
            // ExpressionException (a syntax error) or the token manager's TokenMgrError (a character it has no token
            // for): the text is not an expression. The parser's message names the position; it holds only the text.
            return new Parsed(null, null, null, "The expression does not parse: " + firstLine(e.getMessage()));
        }
        for (FunctionInvocation call : exp.getFunctionInvocations(null)) {
            if (call.getFunctionId() != ASTFuncNode.FunctionType.USERDEFINED) {
                continue;   // a built-in math function (exp, sin, …)
            }
            String name = call.getFunctionName();
            if (FIELD_DATA_CALLS.contains(name)) {
                return new Parsed(null, null, null, "Field data functions (" + name + ") cannot be used in a query's "
                        + "functions.");
            }
            if (!ALLOWED_CALLS.contains(name)) {
                return new Parsed(null, null, null, "'" + name + "' is not a function an expression may call.");
            }
        }
        return new Parsed(exp, canonical, shapeOf(canonical, Set.of()).shape, null);
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "syntax error";
        }
        String line = message.strip().split("\\R", 2)[0];
        return line.length() > 200 ? line.substring(0, 200) + "…" : line;
    }

    /** The tokens of an infix expression: string literals, names, numbers, operators, parentheses and commas. */
    private static final Pattern TOKEN = Pattern.compile(
            "'[^']*'|[A-Za-z_][A-Za-z0-9_.]*|[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?|&&|\\|\\||<=|>=|==|!=|[-+*/^<>!()\\,]");

    /** The size of one expression, and how often it uses each of {@code functions} (by name, not as a call). */
    private record Counted(Shape shape, Map<String, Integer> uses) {
    }

    /**
     * Counts an expression's operations and depth from its infix text: every token but parentheses and commas is one
     * node; the depth is the deepest parenthesis nesting (the canonical form parenthesizes every operation inside
     * another) plus the longest run of unary operators, plus one.
     */
    private static Counted shapeOf(String infix, Set<String> functions) {
        Matcher m = TOKEN.matcher(infix);
        long nodes = 0;
        int depth = 0;
        int maxDepth = 0;
        int unary = 0;
        int maxUnary = 0;
        String previous = null;
        Map<String, Integer> uses = new HashMap<>();
        List<String> tokens = new ArrayList<>();
        while (m.find()) {
            tokens.add(m.group());
        }
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            switch (t) {
                case "(" -> {
                    depth++;
                    maxDepth = Math.max(maxDepth, depth);
                }
                case ")" -> depth--;
                case "," -> {
                }
                default -> {
                    nodes++;
                    boolean operator = !Character.isLetterOrDigit(t.charAt(0)) && t.charAt(0) != '_' && t.charAt(0) != '\''
                            && t.charAt(0) != '.';
                    boolean afterOperand = previous != null && !previous.equals("(") && !previous.equals(",")
                            && (Character.isLetterOrDigit(previous.charAt(0)) || previous.charAt(0) == '_'
                            || previous.charAt(0) == '\'' || previous.charAt(0) == '.' || previous.equals(")"));
                    if (operator && (t.equals("-") || t.equals("!")) && !afterOperand) {
                        unary++;
                        maxUnary = Math.max(maxUnary, unary);
                    } else if (!operator) {
                        unary = 0;
                        boolean call = i + 1 < tokens.size() && tokens.get(i + 1).equals("(");
                        if (!call && functions.contains(t)) {
                            uses.merge(t, 1, Integer::sum);
                        }
                    }
                }
            }
            previous = t;
        }
        return new Counted(new Shape(nodes, maxDepth + maxUnary + 1L), uses);
    }

    /**
     * Whether {@code e} is a function over the complexity limits ({@value #MAX_NODES} operations, {@value #MAX_DEPTH}
     * levels, with its functions substituted): a work cap, which the endpoints answer {@code 413 too-large}
     * (lead architect 2026-12-10, CD-106), not a count in the request.
     */
    public static boolean isTooComplex(FieldError e) {
        return TOO_MANY.equals(e.code()) && e.field() != null && e.field().endsWith(".expression");
    }

    private static FieldError tooComplex(String field, String name, Shape shape) {
        return new FieldError(field, TOO_MANY, "'" + name + "' is too complex: with the functions it uses substituted it "
                + "has " + shape.nodes + " operations " + shape.depth + " levels deep; at most " + MAX_NODES
                + " operations " + MAX_DEPTH + " levels deep.");
    }

    // ------------------------------------------------------------------ against the dataset

    /**
     * A query's functions checked against a dataset and added to its view: {@link #info} is the dataset's
     * {@code DatasetInfo} with the functions as function variables (so validation, the argument sizes of the read's
     * reservation and FM-5's masking treat them as stored functions), {@link #outputFunctions} what storage evaluates.
     */
    public static final class Resolved {
        private final List<FieldError> errors;
        private final DatasetInfo info;
        private final List<DatasetVariable> functions;
        private final Map<String, Shape> expanded;
        private final List<DatasetVariable> originals;
        private final Map<String, Integer> insideOutside;
        private final long storedFunctionOperations;

        private Resolved(List<FieldError> errors, DatasetInfo info, List<DatasetVariable> functions,
                         Map<String, Shape> expanded, List<DatasetVariable> originals,
                         Map<String, Integer> insideOutside, long storedFunctionOperations) {
            this.errors = errors;
            this.info = info;
            this.functions = functions;
            this.expanded = expanded;
            this.originals = originals;
            this.insideOutside = insideOutside;
            this.storedFunctionOperations = storedFunctionOperations;
        }

        /** {@code validation-failed} errors; when not empty, nothing else is set. */
        public List<FieldError> errors() {
            return errors;
        }

        /**
         * The dataset's view with the query's functions added after its own variables and functions, each with its
         * expanded expression ({@link #evaluated}).
         */
        public DatasetInfo info() {
            return info;
        }

        /** Whether {@code name} is one of the query's functions. */
        public boolean defines(String name) {
            return expanded.containsKey(name);
        }

        /**
         * The operations of {@code name}'s expression with every function it uses substituted (an upper bound: region
         * sizes and normals become one symbol each), for the work limit; 0 when it is not one of the query's functions.
         */
        public long operations(String name) {
            Shape s = expanded.get(name);
            return s == null ? 0 : s.nodes;
        }

        /** How many {@code _INSIDE}/{@code _OUTSIDE} symbols {@code name}'s expanded expression has (the work limit). */
        public int insideOutsideSymbols(String name) {
            return insideOutside.getOrDefault(name, 0);
        }

        /**
         * The operations of the functions stored with the results: storage re-reads and re-binds them (and the
         * evaluated function) once for the function and once per argument it reads ({@code SimulationData.readFunctions}
         * for each lookup), a cost the work limit counts.
         */
        public long storedFunctionOperations() {
            return storedFunctionOperations;
        }

        /**
         * What storage evaluates for {@code name}: the function alone, with its kind and domain and its expression
         * expanded to the results' stored variables ({@link #expand}).
         */
        public AnnotatedFunction evaluated(String name) {
            DatasetVariable v = functions.stream().filter(f -> f.name().equals(name)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(name + " is not one of the query's functions"));
            try {
                return DatasetVariableMapper.toFunction(v);
            } catch (cbit.vcell.parser.ExpressionException e) {
                throw new IllegalStateException("an expanded expression no longer parses", e);
            }
        }

        /**
         * The query's functions as sent (not expanded), each after the functions it uses: the desktop's
         * {@code OutputContext} as RPC receives it. Only tests use it, to put back the evaluation that looked nested
         * functions up by name (their negative control).
         */
        public AnnotatedFunction[] outputFunctions() {
            AnnotatedFunction[] out = new AnnotatedFunction[originals.size()];
            for (int i = 0; i < out.length; i++) {
                try {
                    out[i] = DatasetVariableMapper.toFunction(originals.get(i));
                } catch (cbit.vcell.parser.ExpressionException e) {
                    throw new IllegalStateException("a checked expression no longer parses", e);
                }
            }
            return out;
        }

        /**
         * A hash of what is evaluated for {@code name} (its expanded expression, kind and domain), for the field's
         * version and cache key: two queries that evaluate the same share a cache entry, two that do not never do.
         */
        public String version(String name) {
            DatasetVariable v = functions.stream().filter(f -> f.name().equals(name)).findFirst().orElse(null);
            return v == null ? null : hash(List.of(v));
        }

        /** The query's functions, with their kinds and domains and expanded expressions. */
        List<DatasetVariable> functions() {
            return functions;
        }
    }

    /**
     * The query's functions against a dataset ({@code info}, the stored results' view): a name the dataset has is
     * {@code duplicate}; a symbol that is not {@code t, x, y, z}, a field variable or stored function of the dataset,
     * its {@code _INSIDE}/{@code _OUTSIDE} values or another of the query's functions, and functions that use each
     * other in a cycle, are {@value #EXPRESSION_REJECTED}; an expression that, with the functions it uses substituted,
     * is over {@value #MAX_NODES} operations or {@value #MAX_DEPTH} levels is {@value #TOO_MANY}. A function without a
     * kind gets the one its symbols give, as the desktop's {@code SimulationSymbolTable.getFunctionVariableType} decides
     * it without a domain (volume when nothing tells).
     *
     * @param query a query {@link #validateQuery} found valid
     */
    public static Resolved resolve(DatasetInfo info, List<FunctionDefinition> functions) {
        return resolve(info, new FieldValuesQuery(null, null, null, functions));
    }

    /** {@link #resolve(DatasetInfo, List)} of a field-values query's functions. */
    public static Resolved resolve(DatasetInfo info, FieldValuesQuery query) {
        List<FunctionDefinition> defs = query.functions() == null ? List.of() : query.functions();
        List<FieldError> errors = new ArrayList<>();
        Map<String, DatasetVariable> dataset = new LinkedHashMap<>();
        for (DatasetVariable v : info.variables() == null ? List.<DatasetVariable>of() : info.variables()) {
            dataset.put(v.name(), v);
        }
        Map<String, Integer> index = new LinkedHashMap<>();
        Map<String, Parsed> parsed = new HashMap<>();
        for (int i = 0; i < defs.size(); i++) {
            FunctionDefinition f = defs.get(i);
            if (dataset.containsKey(f.name())) {
                errors.add(new FieldError(FUNCTIONS + "[" + i + "].name", FieldError.DUPLICATE, "The results already "
                        + "have a variable or function named '" + f.name() + "'."));
            }
            index.put(f.name(), i);
            parsed.put(f.name(), parse(f.expression()));
        }
        if (!errors.isEmpty()) {
            return failed(errors);
        }
        // symbols
        Map<String, List<String>> uses = new HashMap<>();
        for (FunctionDefinition f : defs) {
            String at = FUNCTIONS + "[" + index.get(f.name()) + "].expression";
            String[] symbols = parsed.get(f.name()).expression.getSymbols();
            List<String> used = new ArrayList<>();
            for (String s : symbols == null ? new String[0] : symbols) {
                if (SPACE_AND_TIME.contains(s)) {
                    continue;
                }
                if (index.containsKey(s)) {
                    used.add(s);
                    continue;
                }
                DatasetVariable v = dataset.get(s);
                if (v == null) {
                    String base = baseOfInsideOutside(s);
                    DatasetVariable b = base == null ? null : dataset.get(base);
                    if (b != null && !b.function()
                            && (b.kind() == VariableKind.VOLUME || b.kind() == VariableKind.VOLUME_REGION)) {
                        continue;
                    }
                    if (b != null) {
                        errors.add(new FieldError(at, EXPRESSION_REJECTED, "'" + f.name() + "' uses '" + s + "': only a "
                                + "stored volume variable has values beside a membrane (_INSIDE, _OUTSIDE)."));
                        break;
                    }
                    errors.add(new FieldError(at, EXPRESSION_REJECTED, "'" + f.name() + "' uses '" + s + "', which is "
                            + "not a variable or function of the results or of the query."));
                    break;
                }
                if (!FieldValuesMapper.FIELD_KINDS.contains(v.kind())) {
                    // a point variable (FM-20) has its own value, but is not an argument of a function here
                    errors.add(new FieldError(at, EXPRESSION_REJECTED, "'" + f.name() + "' uses '" + s + "', a "
                            + v.kind().value() + " variable, which " + (v.kind() == VariableKind.POINT
                            ? "a function cannot use here." : "has no field values here.")));
                    break;
                }
            }
            uses.put(f.name(), used);
        }
        if (!errors.isEmpty()) {
            return failed(errors);
        }
        // order: each function after those it uses; a cycle is refused
        List<String> order = new ArrayList<>();
        Map<String, Integer> state = new HashMap<>();   // 1 visiting, 2 done
        for (FunctionDefinition f : defs) {
            String cycle = visit(f.name(), uses, state, order, new ArrayList<>());
            if (cycle != null) {
                errors.add(new FieldError(FUNCTIONS + "[" + index.get(f.name()) + "].expression", EXPRESSION_REJECTED,
                        "The functions use each other in a cycle: " + cycle + "."));
                return failed(errors);
            }
        }
        // kinds, in that order
        Map<String, VariableKind> kinds = new HashMap<>();
        List<String> names = new ArrayList<>();
        List<VariableType> types = new ArrayList<>();
        for (DatasetVariable v : dataset.values()) {
            names.add(v.name());
            types.add(DatasetVariableMapper.toVariableType(v.kind()));
        }
        Map<String, FunctionDefinition> byName = new HashMap<>();
        for (FunctionDefinition f : defs) {
            byName.put(f.name(), f);
        }
        for (String name : order) {
            FunctionDefinition f = byName.get(name);
            VariableKind kind = f.kind();
            if (kind == null) {
                kind = inferredKind(name, parsed.get(name).expression, names, types);
            }
            kinds.put(name, kind);
            names.add(name);
            types.add(DatasetVariableMapper.toVariableType(kind));
        }
        // sizes, with the functions they use (the query's and the results' own) substituted
        Map<String, String> expressions = new HashMap<>();
        for (DatasetVariable v : dataset.values()) {
            if (v.function()) {
                expressions.put(v.name(), v.expression());
            }
        }
        for (FunctionDefinition f : defs) {
            expressions.put(f.name(), parsed.get(f.name()).canonical);
        }
        Map<String, Shape> memo = new HashMap<>();
        Map<String, Shape> expanded = new LinkedHashMap<>();
        for (String name : order) {
            Shape s = expandedShape(name, expressions, memo, new LinkedHashSet<>());
            if (s.nodes > MAX_NODES || s.depth > MAX_DEPTH) {
                errors.add(tooComplex(FUNCTIONS + "[" + index.get(name) + "].expression", name, s));
                return failed(errors);
            }
            expanded.put(name, s);
        }
        // each function expanded into one expression of the results' stored variables only: every function it uses,
        // the query's and the results' own, substituted all the way down (within the limits just checked)
        Map<String, Expression> expansions = new HashMap<>();
        Map<String, String> expandedText = new HashMap<>();
        Map<String, Integer> insideOutside = new HashMap<>();
        for (String name : order) {
            Expression e;
            try {
                e = expand(name, expressions, expansions, new LinkedHashSet<>());
            } catch (cbit.vcell.parser.ExpressionException | RuntimeException ex) {
                errors.add(new FieldError(FUNCTIONS + "[" + index.get(name) + "].expression", EXPRESSION_REJECTED,
                        "'" + name + "' cannot be expanded: " + firstLine(ex.getMessage())));
                return failed(errors);
            }
            // a field data call here came from a function stored with the results (decision A, 2026-12-03): the body's
            // own calls were refused by parse. Storage resolves it as for that stored function (#7): the owner's field
            // data, looked up by the results' owner; the read reserves its array and the work limit counts its read
            int io = 0;
            for (String symbol : e.getSymbols() == null ? new String[0] : e.getSymbols()) {
                String base = baseOfInsideOutside(symbol);
                DatasetVariable b = base == null || dataset.containsKey(symbol) ? null : dataset.get(base);
                if (b != null && b.function()) {
                    errors.add(new FieldError(FUNCTIONS + "[" + index.get(name) + "].expression", EXPRESSION_REJECTED,
                            "'" + name + "' uses '" + symbol + "' through a function of the results: only a stored volume "
                                    + "variable has values beside a membrane."));
                    return failed(errors);
                }
                if (b != null) {
                    io++;
                }
            }
            expandedText.put(name, e.infix());
            insideOutside.put(name, io);
        }
        long storedFunctionOperations = 0;
        for (DatasetVariable v : dataset.values()) {
            if (v.function() && v.expression() != null) {
                storedFunctionOperations = saturatingAdd(storedFunctionOperations,
                        shapeOf(v.expression(), Set.of()).shape.nodes);
            }
        }
        // the dataset's view with the functions added, in dependency order, each with its expanded expression (what is
        // evaluated, so the read's argument sizes are those of its stored variables)
        List<DatasetVariable> functions = new ArrayList<>();
        List<DatasetVariable> originals = new ArrayList<>();
        for (String name : order) {
            FunctionDefinition f = byName.get(name);
            functions.add(new DatasetVariable(name, name, kinds.get(name), f.domain(), true, false,
                    expandedText.get(name), FunctionOrigin.OUTPUT_FUNCTION, null));
            originals.add(new DatasetVariable(name, name, kinds.get(name), f.domain(), true, false,
                    parsed.get(name).canonical, FunctionOrigin.OUTPUT_FUNCTION, null));
        }
        List<DatasetVariable> variables = new ArrayList<>(dataset.values());
        variables.addAll(functions);
        DatasetInfo withFunctions = new DatasetInfo(info.simulationId(), info.jobIndex(), info.dataSimulationId(),
                info.resultsVersion(), info.resultsFinal(), info.format(), info.times(), Collections.unmodifiableList(variables), info.outputs(),
                info.dimension(), info.origin(), info.extent(), info.lengthUnit(), info.meshes());
        return new Resolved(List.of(), withFunctions, Collections.unmodifiableList(functions), expanded,
                Collections.unmodifiableList(originals), insideOutside, storedFunctionOperations);
    }

    /**
     * {@code name}'s expression with every function it uses (the query's and the results' own) substituted, recursively,
     * so it refers only to stored variables, their {@code _INSIDE}/{@code _OUTSIDE}, {@code t, x, y, z} and calls.
     * Storage then evaluates it in one pass: no function is looked up by name while it is evaluated (field-values step
     * 7 review: a nested function looked up through the dataset's shared, per-context function list could bind another
     * request's same-named function), and no evaluation recurses (each level held its own arrays).
     */
    private static Expression expand(String name, Map<String, String> expressions, Map<String, Expression> memo,
                                     Set<String> expanding) throws cbit.vcell.parser.ExpressionException {
        Expression known = memo.get(name);
        if (known != null) {
            return new Expression(known);
        }
        if (!expanding.add(name)) {
            throw new cbit.vcell.parser.ExpressionException("the functions use each other in a cycle through '" + name + "'");
        }
        Expression e = new Expression(expressions.get(name));
        String[] symbols = e.getSymbols();
        for (String s : symbols == null ? new String[0] : symbols) {
            if (expressions.containsKey(s) && expressions.get(s) != null) {
                e.substituteInPlace(new Expression(s), expand(s, expressions, memo, expanding));
            }
        }
        expanding.remove(name);
        memo.put(name, new Expression(e));
        return e;
    }

    private static Resolved failed(List<FieldError> errors) {
        return new Resolved(Collections.unmodifiableList(errors), null, List.of(), Map.of(), List.of(), Map.of(), 0);
    }

    /** Depth-first: appends {@code name} after the functions it uses; the cycle as text when there is one. */
    private static String visit(String name, Map<String, List<String>> uses, Map<String, Integer> state, List<String> order,
                                List<String> path) {
        Integer s = state.get(name);
        if (s != null && s == 2) {
            return null;
        }
        if (s != null) {
            List<String> cycle = new ArrayList<>(path.subList(path.indexOf(name), path.size()));
            cycle.add(name);
            return String.join(" → ", cycle);
        }
        state.put(name, 1);
        path.add(name);
        for (String u : uses.getOrDefault(name, List.of())) {
            String cycle = visit(u, uses, state, order, path);
            if (cycle != null) {
                return cycle;
            }
        }
        path.remove(path.size() - 1);
        state.put(name, 2);
        order.add(name);
        return null;
    }

    /** The kind the desktop's rule gives a function without a domain (SimulationSymbolTable.getFunctionVariableType). */
    private static VariableKind inferredKind(String name, Expression expression, List<String> names, List<VariableType> types) {
        try {
            VariableType type = SimulationSymbolTable.getFunctionVariableType(new Function(name, new Expression(expression), null),
                    null, names.toArray(new String[0]), types.toArray(new VariableType[0]), true);
            VariableKind kind = DatasetVariableMapper.kindOf(type);
            return FieldValuesMapper.FIELD_KINDS.contains(kind) ? kind : VariableKind.VOLUME;
        } catch (cbit.vcell.math.InconsistentDomainException | RuntimeException e) {
            return VariableKind.VOLUME;
        }
    }

    /**
     * The size of {@code name}'s expression with the functions it uses substituted, as {@code simplifyFunction}
     * substitutes them: each use of a function replaces one node by that function's expanded tree. Saturates far above
     * the limits, so a function that doubles at every level is counted without being built.
     */
    private static Shape expandedShape(String name, Map<String, String> expressions, Map<String, Shape> memo,
                                       Set<String> expanding) {
        Shape known = memo.get(name);
        if (known != null) {
            return known;
        }
        String text = expressions.get(name);
        if (text == null || !expanding.add(name)) {
            return new Shape(1, 1);   // a stored variable, or a cycle among stored functions (never evaluable anyway)
        }
        Counted c = shapeOf(text, expressions.keySet());
        long nodes = c.shape.nodes;
        long depth = c.shape.depth;
        long deepest = 0;
        for (Map.Entry<String, Integer> u : c.uses.entrySet()) {
            Shape s = expandedShape(u.getKey(), expressions, memo, expanding);
            nodes = saturatingAdd(nodes, saturatingMultiply(s.nodes - 1, u.getValue()));
            deepest = Math.max(deepest, s.depth);
        }
        expanding.remove(name);
        Shape s = new Shape(nodes, saturatingAdd(depth, deepest));
        memo.put(name, s);
        return s;
    }

    private static final long SATURATED = Long.MAX_VALUE / 4;

    private static long saturatingAdd(long a, long b) {
        return Math.min(SATURATED, a + b);
    }

    private static long saturatingMultiply(long a, long b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return a > SATURATED / b ? SATURATED : a * b;
    }

    private static String baseOfInsideOutside(String name) {
        for (String suffix : new String[]{InsideVariable.INSIDE_VARIABLE_SUFFIX, OutsideVariable.OUTSIDE_VARIABLE_SUFFIX}) {
            if (name.endsWith(suffix)) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return null;
    }

    private static String hash(List<DatasetVariable> functions) {
        StringBuilder text = new StringBuilder("client-functions/1");
        for (DatasetVariable f : functions) {
            text.append('\n').append(f.name()).append('\u0000').append(f.expression()).append('\u0000')
                    .append(f.domain() == null ? "" : f.domain()).append('\u0000').append(f.kind().value());
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    // ------------------------------------------------------------------ with the mesh and the read

    /**
     * The {@code validation-failed} errors of the functions' domains on the dataset's mesh, with the request's own
     * indexes: {@code unknown-name} for a domain the mesh does not name, {@code wrong-domain} for a membrane given to a
     * volume function or a compartment to a membrane one. Nothing is checked on a mesh that does not name its
     * subdomains (Chombo, moving boundary, results without names), where nothing is masked either.
     */
    public static List<FieldError> validateDomains(CartesianMesh mesh, Resolved resolved, FieldValuesQuery query) {
        List<FieldError> errors = new ArrayList<>();
        boolean meshNames = MeshMapper.kindOf(mesh) == org.vcell.api.dto.data.MeshKind.CARTESIAN
                && cbit.vcell.solvers.CartesianMeshFactory.isRepresentable(mesh)
                && cbit.vcell.solvers.CartesianMeshFactory.subdomainInfo(mesh) != null;
        if (!meshNames) {
            return errors;
        }
        List<FunctionDefinition> defs = query.functions() == null ? List.of() : query.functions();
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < defs.size(); i++) {
            index.put(defs.get(i).name(), i);
        }
        for (DatasetVariable f : resolved.functions()) {
            if (f.domain() == null) {
                continue;
            }
            for (FieldError e : FieldValuesMapper.validateSubdomain(mesh, f.kind(), f.domain())) {
                String message = e.code().equals(FieldValuesMapper.UNKNOWN_NAME)
                        ? "The mesh has no compartment or membrane named '" + f.domain() + "'."
                        : "'" + f.domain() + "' is not where a " + f.kind().value() + " function has values.";
                errors.add(new FieldError(FUNCTIONS + "[" + index.get(f.name()) + "].domain", e.code(), message));
            }
        }
        return errors;
    }

    /**
     * The detail of an evaluation over {@code vcell.api.data.function-max-work}, answered {@code 413 too-large} as the
     * time-series work limit is (contract-defaults CD-12, CD-106; was {@code 400 too-many}).
     */
    public static String tooCostly(String variable, long work, long values, long maxWork) {
        return "Evaluating '" + variable + "' at its " + values + " values takes about " + work
                + " operations (reads included); a query may take at most " + maxWork + ". Simplify the function.";
    }

    /**
     * The {@code invalid-value} error of a function whose kind has no elements on this mesh (membrane regions of a mesh
     * without membranes): RPC then evaluates it as another kind (the one its arguments give) and labels the values with
     * that, which v2 does not answer.
     */
    public static FieldError noValues(FieldValuesQuery query, String function, VariableKind kind) {
        List<FunctionDefinition> defs = query.functions() == null ? List.of() : query.functions();
        int i = 0;
        while (i < defs.size() && !function.equals(defs.get(i).name())) {
            i++;
        }
        return new FieldError(FUNCTIONS + "[" + i + "].kind", FieldError.INVALID_VALUE, "The mesh has no "
                + kind.value() + " elements, so '" + function + "' has no values of that kind here.");
    }

    /** The {@value #EXPRESSION_REJECTED} error of a function storage could not evaluate (a symbol it cannot bind). */
    public static FieldError notEvaluable(String variable, String reason) {
        return new FieldError(VARIABLE, EXPRESSION_REJECTED, "'" + variable + "' cannot be evaluated on these results: "
                + firstLine(reason));
    }

    /** Arrays in a test's assertion messages. */
    static String describe(List<FieldError> errors) {
        return Arrays.toString(errors.stream().map(e -> e.field() + ":" + e.code()).toArray());
    }
}
