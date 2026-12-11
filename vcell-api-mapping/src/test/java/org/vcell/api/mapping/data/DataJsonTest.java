package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.events.WireJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The data records as JSON: wire values, absent fields, times, and enum values added later (style §2.2). */
@Tag("Fast")
public class DataJsonTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;

    private static final DatasetInfo INFO = new DatasetInfo("301234567", 1, "301234500", "4f9c2a17", true,
            ResultsFormat.MOVING_BOUNDARY, List.of(0.0, 0.1, 0.30000000000000004, 1.0e-300, 4.9e-324),
            List.of(new DatasetVariable("Ca_cyt", "Ca_cyt", VariableKind.VOLUME_REGION, "cyt", false, false, null, null, null),
                    new DatasetVariable("J", "J flux", VariableKind.UNDETERMINED, null, true, false, "(Ca_cyt * 2.0)",
                            FunctionOrigin.LEGACY_USER_DEFINED, "unbound symbol")),
            new DatasetOutputs(true, false), null, null, null, null, null);

    @Test
    public void enumWireValuesAreLowercaseKebabCase() throws Exception {
        for (ResultsFormat f : ResultsFormat.values()) {
            assertEquals(f.name().toLowerCase().replace('_', '-'), f.value());
            assertEquals('"' + f.value() + '"', JSON.writeValueAsString(f));
        }
        for (VariableKind k : VariableKind.values()) {
            assertEquals(k.name().toLowerCase().replace('_', '-'), k.value());
        }
        for (FunctionOrigin o : FunctionOrigin.values()) {
            assertEquals(o.name().toLowerCase().replace('_', '-'), o.value());
        }
        assertEquals("\"volume-region\"", JSON.writeValueAsString(VariableKind.VOLUME_REGION));
        assertEquals("\"legacy-user-defined\"", JSON.writeValueAsString(FunctionOrigin.LEGACY_USER_DEFINED));
    }

    @Test
    public void postProcessingIsSpelledTheSameInEveryEnum() throws Exception {
        // CD-8 (lead architect, 2026-12-10): VariableKind sent "postprocessing" while FunctionOrigin and VtuDomainKind
        // sent "post-processing"; one spelling, before the contract freezes
        assertEquals("\"post-processing\"", JSON.writeValueAsString(VariableKind.POST_PROCESSING));
        assertEquals("\"post-processing\"", JSON.writeValueAsString(FunctionOrigin.POST_PROCESSING));
        assertEquals("\"post-processing\"", JSON.writeValueAsString(org.vcell.api.dto.data.VtuDomainKind.POST_PROCESSING));
        assertEquals(VariableKind.POST_PROCESSING, JSON.readValue("\"post-processing\"", VariableKind.class));
        // the old spelling is no longer a value: a client reads it as one it does not know
        assertEquals(VariableKind.UNKNOWN, JSON.readValue("\"postprocessing\"", VariableKind.class));
    }

    @Test
    public void valuesAddedLaterReadAsUnknown() throws Exception {
        assertEquals(ResultsFormat.UNKNOWN, JSON.readValue("\"fenicsx\"", ResultsFormat.class));
        assertEquals(VariableKind.UNKNOWN, JSON.readValue("\"filament\"", VariableKind.class));
        assertEquals(FunctionOrigin.UNKNOWN, JSON.readValue("\"user-defined\"", FunctionOrigin.class));
        // never matched by constant name or case, and "unknown" itself is not a wire value
        assertEquals(VariableKind.UNKNOWN, JSON.readValue("\"VOLUME\"", VariableKind.class));
        assertEquals(ResultsFormat.UNKNOWN, JSON.readValue("\"unknown\"", ResultsFormat.class));
    }

    @Test
    public void anOldClientReadsANewerInfo() throws Exception {
        String newer = "{\"simulationId\":\"1\",\"jobIndex\":0,\"dataSimulationId\":\"1\",\"resultsVersion\":\"v\","
                + "\"resultsFinal\":false,\"format\":\"fenicsx\",\"times\":[0.0],\"dimension\":3,"
                + "\"variables\":[{\"name\":\"u\",\"displayName\":\"u\",\"kind\":\"cell-data\",\"function\":true,"
                + "\"hidden\":false,\"expression\":\"1.0\",\"functionOrigin\":\"scripted\",\"units\":\"uM\"}],"
                + "\"outputs\":{\"particles\":false,\"nfsimMolecularConfigurations\":false,\"meshes\":true}}";
        DatasetInfo info = JSON.readValue(newer, DatasetInfo.class);
        assertEquals(ResultsFormat.UNKNOWN, info.format());
        assertEquals(VariableKind.UNKNOWN, info.variables().get(0).kind());
        assertEquals(FunctionOrigin.UNKNOWN, info.variables().get(0).functionOrigin());
        // and the desktop's mapper still answers
        assertEquals(1, DatasetInfoMapper.toFunctions(info).length);
    }

    @Test
    public void infoRoundTripsAndTimesAreBitForBit() throws Exception {
        String text = JSON.writeValueAsString(INFO);
        DatasetInfo read = JSON.readValue(text, DatasetInfo.class);
        assertEquals(INFO, read);
        double[] expected = INFO.times().stream().mapToDouble(Double::doubleValue).toArray();
        double[] actual = DatasetInfoMapper.toTimes(read);
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Double.doubleToRawLongBits(expected[i]), Double.doubleToRawLongBits(actual[i]), "time " + i);
        }
        assertArrayEquals(expected, actual);
    }

    @Test
    public void absentFieldsAreOmittedAndValuesAreOnTheWire() throws Exception {
        JsonNode node = JSON.readTree(JSON.writeValueAsString(INFO));
        assertEquals("moving-boundary", node.get("format").asText());
        assertTrue(node.get("times").isArray());
        assertTrue(node.get("times").get(2).isNumber(), "times are JSON numbers (DM-21)");
        JsonNode variable = node.get("variables").get(0);
        assertEquals("volume-region", variable.get("kind").asText());
        assertFalse(variable.has("expression"), "null is absent (style §2.2 rule 2)");
        assertFalse(variable.has("functionOrigin"));
        assertFalse(variable.has("error"));
        JsonNode function = node.get("variables").get(1);
        assertEquals("undetermined", function.get("kind").asText());
        assertFalse(function.has("domain"));
        assertEquals("legacy-user-defined", function.get("functionOrigin").asText());
        assertTrue(node.get("outputs").get("particles").asBoolean());
    }
}
