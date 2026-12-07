package org.vcell.chombo;

import cbit.vcell.solver.SolverTaskDescription;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.chombo.RefinementRoi.RoiType;
import org.vcell.util.CommentStringTokenizer;
import org.vcell.util.DataAccessException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Stored Chombo task descriptions in the two older {@code MeshRefinement} forms, which the reader refused
 * ({@code SimulationTable.getSimulationRep} then loaded the simulation with no task description):
 * <ul>
 * <li>{@code RefinementLevel { RefineRatio n [TagsGrow t] [ROIExpression e;] }} (2012-11 to 2015-03);</li>
 * <li>{@code RefinementRoi { ... TagsGrow t ... }} (2015-03 to 2017-03), where the reader did not consume
 * {@code TagsGrow}'s value ("unexpected identifier 2").</li>
 * </ul>
 * The fixtures under {@code legacy/} are the stored text of public simulations, copied from the server's log.
 */
@Tag("Fast")
public class ChomboSolverSpecLegacyVCMLTest {

	private static String resource(String name) throws IOException {
		try (InputStream in = ChomboSolverSpecLegacyVCMLTest.class.getResourceAsStream("legacy/" + name)) {
			Assertions.assertNotNull(in, name);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static SolverTaskDescription parse(String vcml) throws DataAccessException {
		return new SolverTaskDescription(new CommentStringTokenizer(vcml));
	}

	private static void assertRoi(RefinementRoi roi, RoiType type, int level, String infix) {
		Assertions.assertEquals(type, roi.getType());
		Assertions.assertEquals(level, roi.getLevel());
		Assertions.assertEquals(infix, roi.getRoiExpression().infix());
	}

	/**
	 * Parse the stored text, write it in the current format, parse that again: the two must be equal, and the
	 * written text must use only the current form (RefinementRoi blocks, one TagsGrow, on the spec).
	 */
	private static ChomboSolverSpec parseAndRoundTrip(String name) throws Exception {
		SolverTaskDescription stored = parse(resource(name));
		ChomboSolverSpec spec = stored.getChomboSolverSpec();
		Assertions.assertNotNull(spec, name);

		String written = stored.getVCML();
		SolverTaskDescription reread = parse(written);
		Assertions.assertTrue(reread.compareEqual(stored), name + " round trip:\n" + written);
		Assertions.assertTrue(reread.getChomboSolverSpec().compareEqual(spec), name);
		Assertions.assertEquals(spec.getVCML(), reread.getChomboSolverSpec().getVCML(), name);

		String chombo = spec.getVCML();
		Assertions.assertFalse(chombo.contains(VCMLTokens.REFINEMENT_LEVEL), chombo);
		Assertions.assertEquals(1, chombo.split(VCMLTokens.TAGS_GROW, -1).length - 1, chombo);
		return spec;
	}

	/** The VCML keywords, spelled out so the test does not depend on the constants it checks. */
	private static final class VCMLTokens {
		static final String REFINEMENT_LEVEL = "RefinementLevel";
		static final String TAGS_GROW = "TagsGrow";
	}

	@Test
	public void refinementLevel_withoutRoi() throws Exception {
		ChomboSolverSpec spec = parseAndRoundTrip("refinementLevel_noRoi.vcml");
		List<RefinementRoi> rois = spec.getRefinementRois();
		Assertions.assertEquals(3, rois.size());
		for (int i = 0; i < 3; i++) {
			// a level with no ROI refined every membrane cell
			assertRoi(rois.get(i), RoiType.Membrane, i + 1, "1.0");
		}
		Assertions.assertEquals(3, spec.getNumRefinementLevels());
		Assertions.assertEquals(3, spec.getViewLevel());
		Assertions.assertEquals(ChomboSolverSpec.defaultTagsGrow, spec.getTagsGrow());
		Assertions.assertEquals(List.of(2, 2, 2), spec.getRefineRatioList());
		Assertions.assertEquals(32, spec.getMaxBoxSize());
		Assertions.assertTrue(spec.isSaveChomboOutput());
	}

	@Test
	public void refinementLevel_tagsGrow2() throws Exception {
		ChomboSolverSpec spec = parseAndRoundTrip("refinementLevel_tagsGrow2.vcml");
		Assertions.assertEquals(3, spec.getRefinementRois().size());
		Assertions.assertEquals(2, spec.getTagsGrow());
		Assertions.assertEquals(3, spec.getNumRefinementLevels());
	}

	@Test
	public void refinementLevel_roiPerLevel() throws Exception {
		ChomboSolverSpec spec = parseAndRoundTrip("refinementLevel_roiPerLevel.vcml");
		List<RefinementRoi> rois = spec.getRefinementRois();
		Assertions.assertEquals(3, rois.size());
		assertRoi(rois.get(0), RoiType.Membrane, 1, "1.0");
		assertRoi(rois.get(1), RoiType.Membrane, 2, "(y < 7.5)");
		assertRoi(rois.get(2), RoiType.Membrane, 3, "(y < 5.5)");
	}

	@Test
	public void refinementLevel_tagsGrow0() throws Exception {
		ChomboSolverSpec spec = parseAndRoundTrip("refinementLevel_tagsGrow0_roi.vcml");
		// tags grow was switched off on every level; the single setting keeps that
		Assertions.assertEquals(0, spec.getTagsGrow());
		List<RefinementRoi> rois = spec.getRefinementRois();
		assertRoi(rois.get(2), RoiType.Membrane, 3, "(y < 7.0)");
	}

	@Test
	public void refinementRoi_tagsGrowInRoi() throws Exception {
		ChomboSolverSpec spec = parseAndRoundTrip("refinementRoi_tagsGrow_timeBounds.vcml");
		List<RefinementRoi> rois = spec.getRefinementRois();
		Assertions.assertEquals(1, rois.size());
		assertRoi(rois.get(0), RoiType.Membrane, 2, "1.0");
		Assertions.assertEquals(2, spec.getTagsGrow());
		Assertions.assertEquals(1, spec.getTimeIntervalList().size());
	}

	@Test
	public void refinementRoi_membraneAndVolume() throws Exception {
		ChomboSolverSpec spec = parseAndRoundTrip("refinementRoi_membraneAndVolume.vcml");
		List<RefinementRoi> rois = spec.getRefinementRois();
		Assertions.assertEquals(2, rois.size());
		assertRoi(rois.get(0), RoiType.Membrane, 1, "1.0");
		assertRoi(rois.get(1), RoiType.Volume, 4, "(y > 0.0)");
		Assertions.assertEquals(4, spec.getNumRefinementLevels());
	}

	@Test
	public void refinementRoi_volumeExpression() throws Exception {
		ChomboSolverSpec spec = parseAndRoundTrip("refinementRoi_volumeExpression.vcml");
		List<RefinementRoi> rois = spec.getRefinementRois();
		Assertions.assertEquals(1, rois.size());
		Assertions.assertEquals(RoiType.Volume, rois.get(0).getType());
		Assertions.assertEquals(2, rois.get(0).getLevel());
	}

	@Test
	public void legacyTagsGrowDoesNotOverrideTheSpecSetting() throws Exception {
		String vcml = "ChomboSolverSpec {\n\tMaxBoxSize 32\n\tFillRatio 0.9\n\tTagsGrow 0\n\tMeshRefinement {\n"
				+ "RefinementRoi {\nRoiType Membrane\nLevel 1\nTagsGrow 2\n\tROIExpression 1.0;\n}\n\t}\n}\n";
		ChomboSolverSpec spec = new ChomboSolverSpec(new CommentStringTokenizer(vcml));
		Assertions.assertEquals(0, spec.getTagsGrow());
	}

	@Test
	public void legacyRefineRatioOtherThanTwoReachesTheSolverInput() throws Exception {
		String vcml = "ChomboSolverSpec {\n\tMaxBoxSize 32\n\tFillRatio 0.9\n\tMeshRefinement {\n"
				+ "RefinementLevel {\nRefineRatio 4\n}\nRefinementLevel {\nRefineRatio 2\n}\n\t}\n}\n";
		ChomboSolverSpec spec = new ChomboSolverSpec(new CommentStringTokenizer(vcml));
		Assertions.assertEquals(List.of(4, 2), spec.getRefineRatioList());
		Assertions.assertEquals(2, spec.getNumRefinementLevels());
	}

	/** The current writer's output, pinned: this change must not alter it, and it must still read back. */
	@Test
	public void currentFormatIsUnchanged() throws Exception {
		ChomboSolverSpec spec = new ChomboSolverSpec(32);
		spec.addRefinementRoi(new RefinementRoi(RoiType.Membrane, 1, "1.0"));
		spec.addRefinementRoi(new RefinementRoi(RoiType.Volume, 2, "y > 0"));
		String expected = "ChomboSolverSpec {\n"
				+ "\tMaxBoxSize 32\n"
				+ "\tFillRatio 0.9\n"
				+ "\tSaveVCellOutput true\n"
				+ "\tSaveChomboOutput false\n"
				+ "\tActivateFeatureUnderDevelopment false\n"
				+ "\tSmallVolfracThreshold 0.0\n"
				+ "\tBlockFactor 4\n"
				+ "\tTagsGrow 2\n"
				+ "\tTimeBounds {\n"
				+ "\t}\n"
				+ "\tMeshRefinement {\n"
				+ "RefinementRoi {\n"
				+ "RoiType Membrane\n"
				+ "Level 1\n"
				+ "\tROIExpression 1.0;\n"
				+ "}\n"
				+ "RefinementRoi {\n"
				+ "RoiType Volume\n"
				+ "Level 2\n"
				+ "\tROIExpression (y > 0.0);\n"
				+ "}\n"
				+ "\t}\n"
				+ "}\n";
		Assertions.assertEquals(expected, spec.getVCML());

		ChomboSolverSpec reread = new ChomboSolverSpec(new CommentStringTokenizer(expected));
		Assertions.assertTrue(reread.compareEqual(spec));
		Assertions.assertEquals(expected, reread.getVCML());
	}

	/** Negative controls: the reader still refuses what neither form allows. */
	@Test
	public void malformedRefinementIsStillRefused() {
		String unknownBlock = "ChomboSolverSpec {\n\tMaxBoxSize 32\n\tMeshRefinement {\nRefinementBox {\n}\n\t}\n}\n";
		Assertions.assertThrows(DataAccessException.class,
				() -> new ChomboSolverSpec(new CommentStringTokenizer(unknownBlock)));

		String unknownInLevel = "ChomboSolverSpec {\n\tMaxBoxSize 32\n\tMeshRefinement {\nRefinementLevel {\nRefineRatio 2\nBoxes 3\n}\n\t}\n}\n";
		Assertions.assertThrows(DataAccessException.class,
				() -> new ChomboSolverSpec(new CommentStringTokenizer(unknownInLevel)));

		String unclosedLevel = "ChomboSolverSpec {\n\tMaxBoxSize 32\n\tMeshRefinement {\nRefinementLevel {\nRefineRatio 2\n";
		Assertions.assertThrows(DataAccessException.class,
				() -> new ChomboSolverSpec(new CommentStringTokenizer(unclosedLevel)));
	}
}
