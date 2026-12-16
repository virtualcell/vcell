package cbit.vcell.solver;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cbit.util.kisao.KisaoOntology;
import cbit.util.kisao.KisaoTerm;
import cbit.vcell.math.MathFunctionDefinitions;
import cbit.vcell.math.VariableType.VariableDomain;
import cbit.vcell.parser.ASTFuncNode.FunctionType;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.Expression.FunctionFilter;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.parser.FunctionInvocation;
import cbit.vcell.resource.ResourceUtil;

public class SolverUtilities {
	private static final Logger logger = LogManager.getLogger(SolverUtilities.class);

	public static Expression substituteSizeAndNormalFunctions(Expression origExp, VariableDomain variableDomain) throws ExpressionException {
		Expression exp = new Expression(origExp);
		Set<FunctionInvocation> fiSet = SolverUtilities.getSizeFunctionInvocations(exp);
		for(FunctionInvocation fi : fiSet) {
			String functionName = fi.getFunctionName();
			// replace vcRegionArea('domain') and vcRegionVolume('domain') with vcRegionArea or vcRegionVolume or vcRegionVolume_domain
			// the decision is based on variable domain
			if (variableDomain.equals(VariableDomain.VARIABLEDOMAIN_VOLUME)) {
				exp.substituteInPlace(fi.getFunctionExpression(), new Expression(functionName));
			} else if (variableDomain.equals(VariableDomain.VARIABLEDOMAIN_MEMBRANE)) {
				if (functionName.equals(MathFunctionDefinitions.Function_regionArea_current.getFunctionName())) {
					exp.substituteInPlace(fi.getFunctionExpression(), new Expression(functionName));
				} else {
					String domainName = fi.getArguments()[0].infix();
					// remove single quote
					domainName = domainName.substring(1, domainName.length() - 1);
					exp.substituteInPlace(fi.getFunctionExpression(), new Expression(functionName + "_" + domainName));
				}
			}
		}
		FunctionInvocation[] allFunctions = exp.getFunctionInvocations(null);
		for (FunctionInvocation fi : allFunctions){
			if (fi.getFunctionName().equals(MathFunctionDefinitions.Function_normalX.getFunctionName())){
				exp.substituteInPlace(fi.getFunctionExpression(), new Expression("normalX"));
			}
			if (fi.getFunctionName().equals(MathFunctionDefinitions.Function_normalY.getFunctionName())){
				exp.substituteInPlace(fi.getFunctionExpression(), new Expression("normalY"));
			}
			if (fi.getFunctionName().equals(MathFunctionDefinitions.Function_normalZ.getFunctionName())){
				exp.substituteInPlace(fi.getFunctionExpression(), new Expression("normalZ"));
			}
		}
		return exp;
	}

	public static Set<FunctionInvocation> getSizeFunctionInvocations(Expression expression) {
		if(expression == null){
			return null;
		}
		FunctionInvocation[] functionInvocations = expression.getFunctionInvocations(new FunctionFilter() {
			
			@Override
			public boolean accept(String functionName, FunctionType functionType) {
				if (functionName.equals(MathFunctionDefinitions.Function_regionArea_current.getFunctionName())
						|| functionName.equals(MathFunctionDefinitions.Function_regionVolume_current.getFunctionName())) {
					return true;
				}
				return false;
			}
		});
		Set<FunctionInvocation> fiSet = new HashSet<FunctionInvocation>();
		for (FunctionInvocation fi : functionInvocations){
			fiSet.add(fi);			
		}
		return fiSet;
	}
	
	/** the membrane normal's components, as the math calls them: normalX(), normalY(), normalZ() */
	private static final List<String> MEMBRANE_NORMAL_FUNCTIONS = List.of(
			MathFunctionDefinitions.Function_normalX.getFunctionName(),
			MathFunctionDefinitions.Function_normalY.getFunctionName(),
			MathFunctionDefinitions.Function_normalZ.getFunctionName());

	/**
	 * Where a math calls the membrane's normal ({@code normalX()}, {@code normalY()}, {@code normalZ()}), each list in
	 * the order X, Y, Z: in a membrane's velocity, and anywhere else its subdomains reach.
	 */
	public record MembraneNormalUse(List<String> inVelocity, List<String> elsewhere) {
	}

	/**
	 * The membrane-normal functions {@code math}'s subdomains reach, through the functions they use, followed to any
	 * depth: in a membrane's velocity, and elsewhere (equations, jump conditions, initial conditions, jump processes,
	 * point positions, events). A function nothing uses is not followed: a solver never evaluates it. A math with no
	 * membrane has no normal to read and is not scanned.
	 */
	public static MembraneNormalUse membraneNormalFunctionsUsed(cbit.vcell.math.MathDescription math) {
		List<Expression> velocities = new ArrayList<>();
		List<Expression> elsewhere = new ArrayList<>();
		if (java.util.Collections.list(math.getSubDomains()).stream().noneMatch(cbit.vcell.math.MembraneSubDomain.class::isInstance)) {
			return new MembraneNormalUse(List.of(), List.of());
		}
		for (cbit.vcell.math.SubDomain subDomain : java.util.Collections.list(math.getSubDomains())) {
			List<Expression> all = new ArrayList<>();
			subDomain.getAllExpressions(all, math);
			if (subDomain instanceof cbit.vcell.math.MembraneSubDomain membrane) {
				List<Expression> velocity = java.util.stream.Stream.of(
						membrane.getVelocityX(), membrane.getVelocityY(), membrane.getVelocityZ())
						.filter(java.util.Objects::nonNull).toList();
				velocities.addAll(velocity);
				all.removeIf(e -> velocity.stream().anyMatch(v -> v == e));
				for (cbit.vcell.math.JumpCondition jump : java.util.Collections.list(membrane.getJumpConditions())) {
					all.addAll(jump.getExpressions(math));
				}
			}
			elsewhere.addAll(all);
		}
		for (java.util.Iterator<cbit.vcell.math.Event> events = math.getEvents(); events.hasNext(); ) {
			cbit.vcell.math.Event event = events.next();
			elsewhere.add(event.getTriggerExpression());
			if (event.getDelay() != null) {
				elsewhere.add(event.getDelay().getDurationExpression());
			}
			for (java.util.Iterator<cbit.vcell.math.Event.EventAssignment> assignments = event.getEventAssignments();
					assignments != null && assignments.hasNext(); ) {
				elsewhere.add(assignments.next().getAssignmentExpression());
			}
		}
		return new MembraneNormalUse(normalsReached(math, velocities), normalsReached(math, elsewhere));
	}

	/** the membrane-normal functions {@code expressions} call, directly or through the math's functions */
	private static List<String> normalsReached(cbit.vcell.math.MathDescription math, List<Expression> expressions) {
		Set<String> called = new HashSet<>();
		Set<String> followed = new HashSet<>();
		java.util.ArrayDeque<Expression> pending = new java.util.ArrayDeque<>();
		expressions.stream().filter(java.util.Objects::nonNull).forEach(pending::add);
		while (!pending.isEmpty()) {
			Expression exp = pending.pop();
			FunctionInvocation[] calls = exp.getFunctionInvocations(null);
			if (calls != null) {
				for (FunctionInvocation call : calls) {
					if (MEMBRANE_NORMAL_FUNCTIONS.contains(call.getFunctionName())) {
						called.add(call.getFunctionName());
					}
				}
			}
			String[] symbols = exp.getSymbols();
			if (symbols != null) {
				for (String symbol : symbols) {
					if (math.getVariable(symbol) instanceof cbit.vcell.math.Function function && followed.add(symbol)
							&& function.getExpression() != null) {
						pending.add(function.getExpression());
					}
				}
			}
		}
		return MEMBRANE_NORMAL_FUNCTIONS.stream().filter(called::contains).toList();
	}

	/** why a solver cannot run a math that uses the membrane's normal, and what the user can do instead */
	public record MembraneNormalRefusal(String reason, String remedy) {
		/** both, as one message (a solver's start refused) */
		public String message() {
			return reason + " " + remedy;
		}
	}

	/**
	 * Why {@code solverDescription} cannot run {@code math}: the membrane-normal functions its subdomains use (see
	 * {@link #membraneNormalFunctionsUsed}) that the solver has no value for; null if there are none. Stated before a
	 * run (see {@link Simulation#gatherIssues} and {@code SolverFactory.createSolver}) rather than as a failure inside
	 * the solver.
	 * <ul>
	 * <li>The FEniCSx solver reads the normal in the moving membrane's velocity only (vcell-fenics turns
	 * {@code normalX()}, {@code normalY()}, {@code normalZ()} there into {@code geom.normal}): X and Y, and Z in 3D.</li>
	 * <li>The Moving Boundary solver (2D only) has {@code normalX} and {@code normalY} in any expression.</li>
	 * <li>No other solver has a membrane normal: finite volume, Chombo, Smoldyn and the rest.</li>
	 * </ul>
	 */
	public static MembraneNormalRefusal membraneNormalRefusal(cbit.vcell.math.MathDescription math, SolverDescription solverDescription) {
		if (math == null || solverDescription == null) {
			return null;
		}
		int dimension = math.getGeometry() == null ? 0 : math.getGeometry().getDimension();
		MembraneNormalUse use = membraneNormalFunctionsUsed(math);
		List<String> velocityRefused;
		List<String> elsewhereRefused;
		if (solverDescription == SolverDescription.FEniCSx) {
			List<String> evaluated = dimension == 3 ? MEMBRANE_NORMAL_FUNCTIONS : MEMBRANE_NORMAL_FUNCTIONS.subList(0, 2);
			velocityRefused = use.inVelocity().stream().filter(f -> !evaluated.contains(f)).toList();
			elsewhereRefused = use.elsewhere();
		} else if (solverDescription == SolverDescription.MovingBoundary) {
			List<String> evaluated = MEMBRANE_NORMAL_FUNCTIONS.subList(0, 2);
			velocityRefused = use.inVelocity().stream().filter(f -> !evaluated.contains(f)).toList();
			elsewhereRefused = use.elsewhere().stream().filter(f -> !evaluated.contains(f)).toList();
		} else {
			velocityRefused = use.inVelocity();
			elsewhereRefused = use.elsewhere();
		}
		if (velocityRefused.isEmpty() && elsewhereRefused.isEmpty()) {
			return null;
		}
		List<String> where = new ArrayList<>();
		if (!velocityRefused.isEmpty()) {
			where.add(calls(velocityRefused) + " in a membrane's velocity");
		}
		if (!elsewhereRefused.isEmpty()) {
			where.add(calls(elsewhereRefused) + (velocityRefused.isEmpty() ? "" : " elsewhere") + " in its equations");
		}
		String reason = "The solver '" + solverDescription.getDisplayLabel() + "' cannot evaluate the membrane normal "
				+ "that this model's math uses (" + String.join("; ", where) + "): "
				+ (solverDescription == SolverDescription.FEniCSx
						? "it reads the normal only in the moving membrane's velocity, and normalZ() only in 3D."
						: solverDescription == SolverDescription.MovingBoundary
						? "it has normalX() and normalY() only (it runs 2D geometries)."
						: "it has no membrane normal.");
		String remedy;
		if (solverDescription == SolverDescription.FEniCSx) {
			remedy = "Use the membrane's normal only in its velocity (the geometry's Kinematics), and normalZ() only in a 3D geometry.";
		} else if (!elsewhereRefused.isEmpty()) {
			// no solver reads the normal there but Moving Boundary (2D): FEniCSx would refuse it too
			remedy = "Use the membrane's normal only in its velocity (the geometry's Kinematics)"
					+ (SolverDescription.FEniCSx.isOffered() ? ", and choose the FEniCSx solver, which moves a membrane along "
					+ "its normal (normalX(), normalY() and, in 3D, normalZ())." : ".");
		} else if (SolverDescription.FEniCSx.isOffered()) {
			remedy = "Choose the FEniCSx solver, which moves a membrane along its normal (normalX(), normalY() and, in 3D, "
					+ "normalZ()), or write the membrane's velocity as a function of position (x, y, z).";
		} else {
			remedy = "Write the membrane's velocity as a function of position (x, y, z) instead of the normal.";
		}
		return new MembraneNormalRefusal(reason, remedy);
	}

	private static String calls(List<String> functions) {
		return String.join(", ", functions.stream().map(f -> f + "()").toList());
	}

	public static boolean isPowerOf2(int n) {
		return n != 0 && ((n & (n-1)) == 0);
	}

	/**
	 * Ensure solvers extracted from resources and registered as property
	 * @param sd the solver description
	 * @return array of exes used by provided solver
	 * @throws IOException, {@link UnsupportedOperationException} if no exe for this solver
	 */
	public static File[] getExes(SolverDescription sd) throws IOException {
		SolverExecutable se = sd.getSolverExecutable(); 
		if (se != null) {
			SolverExecutable.NameInfo[] nameInfos = se.getNameInfo();
			File files[] = new File[nameInfos.length];
			for (int i = 0; i < nameInfos.length; ++i) {
				SolverExecutable.NameInfo ni = nameInfos[i];
				File exe = ResourceUtil.findSolverExecutable(ni.exeName);
				files[i] = exe; 
			}
			return files;
		}
		throw new UnsupportedOperationException("SolverDescription " + sd + " has no executable");
	}

	/**
	 * calls {@link #getExes(SolverDescription)} if solver requires executables,
	 * no-op otherwise
	 */
	public static void prepareSolverExecutable(SolverDescription solverDescription) throws IOException {
		if (solverDescription.getSolverExecutable() != null) {
			getExes(solverDescription);
		}
	}
	
	public static SolverDescription matchSolverWithKisaoId(String originalId, boolean exactMatchOnly) {
		
		// if originating from SED-ML it will likely come in a wrong format using colon
		
		String fixedId = originalId.replace(":","_");
		
		 KisaoTerm originalKisaoTerm = KisaoOntology.getInstance().getTermById(fixedId);
		 if(originalKisaoTerm == null) {
			 return null;		// kisao id not found in ontology
		 }
		 
		 // ----- cross fingers and hope that the original kisao is a match
		 List<SolverDescription> matchingSolverDescriptions = new ArrayList<>();
		 matchingSolverDescriptions = matchByKisaoId(originalKisaoTerm);
		 if(!matchingSolverDescriptions.isEmpty()) {
			 return matchingSolverDescriptions.get(0);		// exact match
		 }
		 
		 // ----- We don't have a match; see if the user doesn't want us substituting, and if so return execution.
		 if(SolverUtilities.needsExactMatch(exactMatchOnly)) return null;
		 
		 
		 // ----- make descendant list and check them all until a match is found
		 List<KisaoTerm> descendantList = KisaoOntology.makeDescendantList(originalKisaoTerm);
		 if(descendantList.isEmpty()) {
			 if(!originalKisaoTerm.getId().equals("KISAO_0000000")) {
				 return attemptLastResortMatch(originalKisaoTerm);
			 } else {
				 return null;		// for KISAO_0000000
			 }
		 }

		 for(KisaoTerm descendant : descendantList) {
			 matchingSolverDescriptions = matchByKisaoId(descendant);
			 if(!matchingSolverDescriptions.isEmpty()) {
				 return matchingSolverDescriptions.get(0);
			 }
		 }

		 KisaoTerm last = descendantList.get(descendantList.size()-1);
		 logger.info("No direct match with any descendant, trying last resort match for descendant " + last.getId());
		 return attemptLastResortMatch(last);
	}

	private static List<SolverDescription> matchByKisaoId(KisaoTerm candidate) {
        List<SolverDescription> solverDescriptions = new ArrayList<>();
		for (SolverDescription sd : SolverDescription.values()) {
			if (sd.getKisao().contains(":") || sd.getKisao().contains("_")) {
				logger.trace(sd.getKisao());
			} else if ("KISAO".equals(sd.getKisao())){
				logger.info("Skipping not-yet-created KiSAO term");
			} else {
				logger.warn("`{}` is bad KiSAO formating, skipping", sd.getKisao());
				continue;
			}
			String s1 = candidate.getId();
			String s2 = sd.getKisao();
			s2 = s2.replace(":", "_");
			if(s1.equalsIgnoreCase(s2)) {
				solverDescriptions.add(sd);
			}
		}
		return solverDescriptions;
	}

	private static SolverDescription attemptLastResortMatch(KisaoTerm last) {
        return switch (last.getId()) {
            case "KISAO_0000056" -> SolverDescription.Smoldyn; // Livermore Solver
            case "KISAO_0000094" /* Livermore Solver */, "KISAO_0000284" /* ? missing ? */,
				 "KISAO_0000433" /* CVODE-like method */, "KISAO_0000694" /* ODE-solver */ ->
                    SolverDescription.CVODE;
            case "KISAO_0000281" /*multi-step method*/ ->
                    SolverDescription.AdamsMoulton;
            case "KISAO_0000319" /*Monte-carlo*/ ->
                    SolverDescription.StochGibson;
            case "KISAO_0000352" /* Hybrid-method */ ->
                    SolverDescription.HybridMilstein;
            case "KISAO_0000369" /* partial differential equation discretization method */,
				 "KISAO_0000398" /* iterative method for solving a system of equations */ ->
                    SolverDescription.SundialsPDE;
            case "KISAO_0000377" /* one-step method */ ->
                    SolverDescription.RungeKuttaFehlberg;
            case "KISAO_0000408" /* Newton type method */ ->
                    SolverDescription.IDA;
            default -> {
                logger.error("Failed last resort match for descendant {}", last.getId());
                yield null;
            }
        };
	}

	private static boolean needsExactMatch(boolean cmdRequestedMatch){
		final String ENV_VAR_NAME = "ALGORITHM_SUBSTITUTION_POLICY";
		boolean result;
		// Get the BSTS env-var
		String envVar = Optional.ofNullable(System.getenv(ENV_VAR_NAME)).orElse("ANY"), message = null;
		switch (envVar){
			case "SAME_METHOD":
			case "SAME_MATH":
			case "SIMILAR_APPROXIMATIONS":
			case "DISTINCT_APPROXIMATIONS":
			case "DISTICT_SCALES":
			case "SAME_VARIABLES":
				result = true;
				break;
			case "SIMILAR_VARIABLES":
			case "SAME_FRAMEWORK":
			case "ANY":
				result = false;
				break;
			case "NONE": // Since we try anyway with the sundials solvers, we need to throw an exception here.
				if (message == null) 
					message = String.format("User specifically requested no substitutions using envrionment variable \"%s\".", ENV_VAR_NAME);
			default:
				if (message == null) message = String.format("Environment varaible (\"%s\") value encountered <%s>.", ENV_VAR_NAME, envVar);
				logger.error(message);
				throw new IllegalArgumentException(message);
		}
		return result || cmdRequestedMatch; 
	}
}
