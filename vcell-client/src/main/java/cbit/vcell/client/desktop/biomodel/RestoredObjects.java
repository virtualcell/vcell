package cbit.vcell.client.desktop.biomodel;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.data.DataSymbol;
import cbit.vcell.mapping.AssignmentRule;
import cbit.vcell.mapping.BioEvent;
import cbit.vcell.mapping.RateRule;
import cbit.vcell.mapping.ReactionContext;
import cbit.vcell.mapping.ReactionRuleSpec;
import cbit.vcell.mapping.ReactionSpec;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SpeciesContextSpec;
import cbit.vcell.mapping.spatial.SpatialObject;
import cbit.vcell.mapping.spatial.processes.SpatialProcess;
import cbit.vcell.model.Model;
import cbit.vcell.model.Parameter;
import cbit.vcell.model.RbmObservable;
import cbit.vcell.model.ReactionParticipant;
import cbit.vcell.model.ReactionRule;
import cbit.vcell.model.ReactionStep;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.model.Structure;
import cbit.vcell.modelopt.AnalysisTask;
import cbit.vcell.solver.Simulation;
import org.vcell.model.rbm.MolecularType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Finds, in a BioModel that undo or redo put in place of another, the object that stands for one of the replaced
 * model: the same kind of object with the same name in the same place. An object the step renamed is found too, as the
 * one name of its kind that came for the one that went.
 */
final class RestoredObjects {
	private final Map<Object, Object> restoredByReplaced = new IdentityHashMap<>();

	RestoredObjects(BioModel replaced, BioModel restored){
		this.restoredByReplaced.put(replaced, restored);
		this.pairModel(replaced.getModel(), restored.getModel());
		this.pair(replaced.getSimulations(), restored.getSimulations(), Simulation::getName);
		this.pair(replaced.getSimulationContexts(), restored.getSimulationContexts(), SimulationContext::getName);
		for (SimulationContext replacedContext : replaced.getSimulationContexts()) {
			SimulationContext restoredContext = this.find(replacedContext);
			if (null != restoredContext) this.pairApplication(replacedContext, restoredContext);
		}
	}

	/** @return what stands for this object of the replaced model in the restored one, or null if nothing does */
	@SuppressWarnings("unchecked") // an object is only ever paired with one of its own kind
	<T> T find(T replacedObject){
		return (T) this.restoredByReplaced.get(replacedObject);
	}

	private void pairModel(Model replaced, Model restored){
		this.restoredByReplaced.put(replaced, restored);
		this.pair(replaced.getStructures(), restored.getStructures(), Structure::getName);
		this.pair(replaced.getSpeciesContexts(), restored.getSpeciesContexts(), SpeciesContext::getName);
		this.pair(replaced.getModelParameters(), restored.getModelParameters(), Parameter::getName);
		this.pair(replaced.getRbmModelContainer().getMolecularTypeList(), restored.getRbmModelContainer().getMolecularTypeList(), MolecularType::getName);
		this.pair(replaced.getRbmModelContainer().getObservableList(), restored.getRbmModelContainer().getObservableList(), RbmObservable::getName);
		this.pair(replaced.getRbmModelContainer().getReactionRuleList(), restored.getRbmModelContainer().getReactionRuleList(), ReactionRule::getName);
		this.pair(replaced.getReactionSteps(), restored.getReactionSteps(), ReactionStep::getName);
		for (ReactionStep replacedReaction : replaced.getReactionSteps()) {
			ReactionStep restoredReaction = this.find(replacedReaction);
			if (null == restoredReaction) continue;
			this.pair(replacedReaction.getKinetics().getKineticsParameters(), restoredReaction.getKinetics().getKineticsParameters(), Parameter::getName);
			this.pair(replacedReaction.getReactionParticipants(), restoredReaction.getReactionParticipants(), RestoredObjects::participantName);
		}
	}

	private void pairApplication(SimulationContext replaced, SimulationContext restored){
		ReactionContext replacedReactions = replaced.getReactionContext();
		ReactionContext restoredReactions = restored.getReactionContext();
		this.pair(replacedReactions.getSpeciesContextSpecs(), restoredReactions.getSpeciesContextSpecs(), spec -> spec.getSpeciesContext().getName());
		this.pair(replacedReactions.getReactionSpecs(), restoredReactions.getReactionSpecs(), spec -> spec.getReactionStep().getName());
		this.pair(replacedReactions.getReactionRuleSpecs(), restoredReactions.getReactionRuleSpecs(), spec -> spec.getReactionRule().getName());
		this.pair(replaced.getAnalysisTasks(), restored.getAnalysisTasks(), AnalysisTask::getName);
		this.pair(replaced.getBioEvents(), restored.getBioEvents(), BioEvent::getName);
		this.pair(replaced.getRateRules(), restored.getRateRules(), RateRule::getName);
		this.pair(replaced.getAssignmentRules(), restored.getAssignmentRules(), AssignmentRule::getName);
		this.pair(replaced.getSpatialObjects(), restored.getSpatialObjects(), SpatialObject::getName);
		this.pair(replaced.getSpatialProcesses(), restored.getSpatialProcesses(), SpatialProcess::getName);
		this.pair(replaced.getSimulationContextParameters(), restored.getSimulationContextParameters(), Parameter::getName);
		this.pair(replaced.getDataContext().getDataSymbols(), restored.getDataContext().getDataSymbols(), DataSymbol::getName);
	}

	// a species can be in a reaction as reactant, product and catalyst
	private static String participantName(ReactionParticipant participant){
		return participant.getClass().getSimpleName() + " " + participant.getSpeciesContext().getName();
	}

	private <T> void pair(T[] replaced, T[] restored, Function<? super T, String> nameOf){
		// either can be null: a list never filled
		this.pair(null == replaced ? List.of() : Arrays.asList(replaced), null == restored ? List.of() : Arrays.asList(restored), nameOf);
	}

	private <T> void pair(List<T> replaced, List<T> restored, Function<? super T, String> nameOf){
		Map<String, T> cameByName = new LinkedHashMap<>();
		for (T object : restored) cameByName.put(nameOf.apply(object), object);
		List<T> gone = new ArrayList<>();
		for (T object : replaced) {
			T sameName = cameByName.remove(nameOf.apply(object));
			if (null == sameName) gone.add(object);
			else this.restoredByReplaced.put(object, sameName);
		}
		// one went and one came: the step renamed it
		if (1 == gone.size() && 1 == cameByName.size()) this.restoredByReplaced.put(gone.get(0), cameByName.values().iterator().next());
	}
}
