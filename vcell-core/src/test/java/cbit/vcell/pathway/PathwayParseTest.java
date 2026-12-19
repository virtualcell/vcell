package cbit.vcell.pathway;

import cbit.util.xml.XmlUtil;
import com.google.common.io.Resources;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.pathway.*;
import org.vcell.pathway.id.URIUtil;
import org.vcell.pathway.persistence.BiopaxProxy;
import org.vcell.pathway.persistence.PathwayIOUtil;
import org.vcell.pathway.persistence.PathwayProducerBiopax3;
import org.vcell.pathway.persistence.PathwayReaderBiopax3;
import org.vcell.pathway.persistence.RDFXMLContext;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@Tag("Fast")
public class PathwayParseTest {

    /**
     * Reactome pathway R-HSA-5683177 ("Defective ABCC8 can cause hypo- and hyper-glycemias") as Reactome's
     * BioPAX Level 3 exporter served it on 2026-12-18, from
     * https://reactome.org/ReactomeRESTfulAPI/RESTfulWS/biopaxExporter/Level3/5683177 -
     * the download the desktop client's Pathway Commons panel imports.
     */
    private static final String REACTOME_LEVEL3_RESOURCE = "org/vcell/pathway/reactome-5683177-biopax3.xml";
    private static final String BIOPAX_LEVEL3_NAMESPACE_URI = "http://www.biopax.org/release/biopax-level3.owl#";
    private static final Namespace RDF_NS = Namespace.getNamespace("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");

// -----------------------------------------------------------------------------------------------------------------

    @Test
    public void reactomeLevel3ImportTest() throws IOException {
        Document document = PathwayParseTest.readReactomeLevel3Document();
        Element rootElement = document.getRootElement();
        assertEquals("rdf:RDF", rootElement.getQualifiedName(), "Expected root element <rdf:RDF>");
        assertFalse(PathwayIOUtil.isBiopaxLevel2(rootElement), "A BioPAX Level 3 document was taken for Level 2");

        // what the file holds, by BioPAX class
        Map<String, Integer> xmlCounts = PathwayParseTest.countTopLevelElements(rootElement);

        // the same call the client makes on a downloaded pathway
        PathwayModel pathwayModel = PathwayIOUtil.extractPathwayFromJDOM(document, new RDFXMLContext(), null);

        // every entity in the file is in the model, once (utility classes such as xrefs are held by them)
        assertEquals(xmlCounts.get("Pathway"), pathwayModel.getObjects(Pathway.class).size(), "Pathway count");
        assertEquals(xmlCounts.get("BiochemicalReaction"), pathwayModel.getObjects(BiochemicalReaction.class).size(), "BiochemicalReaction count");
        assertEquals(xmlCounts.get("Catalysis"), pathwayModel.getObjects(Catalysis.class).size(), "Catalysis count");
        assertEquals(xmlCounts.get("Complex"), pathwayModel.getObjects(Complex.class).size(), "Complex count");
        assertEquals(xmlCounts.get("Protein"), pathwayModel.getObjects(Protein.class).size(), "Protein count");
        assertEquals(xmlCounts.get("SmallMolecule"), pathwayModel.getObjects(SmallMolecule.class).size(), "SmallMolecule count");
        for (BioPaxObject bpObject : pathwayModel.getBiopaxObjects()) {
            assertFalse(bpObject instanceof BiopaxProxy.RdfObjectProxy, "Unresolved reference left in the model: " + bpObject.getID());
            // rdf:ID="X" under xml:base ".../5683177#" is ".../5683177#X", not ".../5683177##X"
            assertFalse(bpObject.getID().contains("##"), "Malformed ID " + bpObject.getID());
        }

        // references resolve to the objects in the model, not to stand-ins
        Set<BiochemicalReaction> reactions = pathwayModel.getObjects(BiochemicalReaction.class);
        Pathway pathway = pathwayModel.getObjects(Pathway.class).iterator().next();
        assertSame(pathway, pathwayModel.getTopLevelPathway(), "Top-level pathway");
        assertEquals(reactions, new HashSet<>(pathway.getPathwayComponentInteraction()), "Pathway components");
        assertTrue(pathway.getPathwayComponentPathway().isEmpty(),
                "The reactions were also kept as sub-pathways: " + pathway.getPathwayComponentPathway());
        assertEquals(xmlCounts.get("PathwayStep"), pathway.getPathwayOrder().size(), "Pathway steps");
        for (PathwayStep pathwayStep : pathway.getPathwayOrder()) {
            assertFalse(pathwayStep instanceof BiopaxProxy.RdfObjectProxy, "Pathway step left unresolved");
            assertTrue(pathwayStep.getStepProcessPathway().isEmpty(),
                    "Step processes were also kept as sub-pathways: " + pathwayStep.getStepProcessPathway());
            for (Interaction interaction : pathwayStep.getStepProcessInteraction()) {
                assertFalse(interaction instanceof BiopaxProxy.RdfObjectProxy, "Step process left unresolved: " + interaction.getID());
            }
        }
        Catalysis catalysis = pathwayModel.getObjects(Catalysis.class).iterator().next();
        assertTrue(reactions.contains(catalysis.getControlledInteraction()), "Catalysis does not control a reaction of the model");
        assertEquals(1, catalysis.getPhysicalControllers().size(), "Catalysis controllers");
        Set<Protein> proteins = pathwayModel.getObjects(Protein.class);
        for (Protein protein : proteins) {
            assertFalse(protein.getName().isEmpty(), "Protein without a name: " + protein.getID());
            assertNotNull(protein.getCellularLocation(), "Cellular location of " + protein.getID());
            if (protein.getMemberPhysicalEntity().isEmpty()) {
                assertTrue(protein.getEntityReference() instanceof ProteinReference, "Protein reference of " + protein.getID());
                assertFalse(protein.getEntityReference() instanceof BiopaxProxy.RdfObjectProxy, "Protein reference left unresolved");
                continue;
            }
            // a generic protein, such as "ABCC8 mutants (HHF1)", names its members instead of a reference
            for (PhysicalEntity member : protein.getMemberPhysicalEntity()) {
                assertTrue(proteins.contains(member), "Member " + member.getID() + " of " + protein.getID() + " is not a protein of the model");
            }
        }

        // the pathway survives being saved in a BioModel: VCML stores it through the producer and reads it back
        Element savedRootElement = new Element("RDF", PathwayParseTest.RDF_NS);
        new PathwayProducerBiopax3(new RDFXMLContext()).getXML(pathwayModel, savedRootElement);
        Namespace bpNamespace = Namespace.getNamespace(PathwayParseTest.BIOPAX_LEVEL3_NAMESPACE_URI);
        Element savedPathway = savedRootElement.getChild("Pathway", bpNamespace);
        assertNotNull(savedPathway, "Pathway not saved");
        // each reaction once: a stand-in left behind used to save it a second time, as a sub-pathway
        assertEquals(reactions.size(), savedPathway.getChildren("pathwayComponent", bpNamespace).size(), "Saved pathway components");
        PathwayModel reloadedModel = new PathwayReaderBiopax3(new RDFXMLContext()).parse(savedRootElement, false);
        reloadedModel.reconcileReferences(null);
        assertEquals(PathwayParseTest.countClasses(pathwayModel), PathwayParseTest.countClasses(reloadedModel), "Model after save and reload");
    }

    /**
     * A pathway whose components start with a sub-pathway. Each component is read as two stand-ins, one per
     * possible kind, and reconciling drops the wrong one; dropping used to skip the next component, which
     * then stayed a stand-in. The sub-pathway reference stays a stand-in by design (see Pathway.replace).
     */
    @Test
    public void subPathwayComponentsTest() {
        String bpNamespaceUri = PathwayParseTest.BIOPAX_LEVEL3_NAMESPACE_URI;
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<rdf:RDF xmlns:rdf=\"" + PathwayParseTest.RDF_NS.getURI() + "\" xmlns:bp=\"" + bpNamespaceUri + "\" xml:base=\"http://example.org/test#\">\n"
                + "  <bp:Pathway rdf:ID=\"Pathway1\">\n"
                + "    <bp:pathwayComponent rdf:resource=\"#Pathway2\" />\n"
                + "    <bp:pathwayComponent rdf:resource=\"#BiochemicalReaction1\" />\n"
                + "    <bp:pathwayComponent rdf:resource=\"#BiochemicalReaction2\" />\n"
                + "    <bp:pathwayOrder rdf:resource=\"#PathwayStep1\" />\n"
                + "    <bp:displayName>outer</bp:displayName>\n"
                + "  </bp:Pathway>\n"
                + "  <bp:Pathway rdf:ID=\"Pathway2\">\n"
                + "    <bp:pathwayComponent rdf:resource=\"#BiochemicalReaction2\" />\n"
                + "    <bp:displayName>inner</bp:displayName>\n"
                + "  </bp:Pathway>\n"
                + "  <bp:PathwayStep rdf:ID=\"PathwayStep1\">\n"
                + "    <bp:stepProcess rdf:resource=\"#BiochemicalReaction1\" />\n"
                + "    <bp:stepProcess rdf:resource=\"#Catalysis1\" />\n"
                + "  </bp:PathwayStep>\n"
                + "  <bp:BiochemicalReaction rdf:ID=\"BiochemicalReaction1\"><bp:displayName>r1</bp:displayName></bp:BiochemicalReaction>\n"
                + "  <bp:BiochemicalReaction rdf:ID=\"BiochemicalReaction2\"><bp:displayName>r2</bp:displayName></bp:BiochemicalReaction>\n"
                + "  <bp:Catalysis rdf:ID=\"Catalysis1\"><bp:controlled rdf:resource=\"#BiochemicalReaction1\" /></bp:Catalysis>\n"
                + "</rdf:RDF>\n";
        Document document = XmlUtil.stringToXML(xml, null);

        PathwayModel pathwayModel = PathwayIOUtil.extractPathwayFromJDOM(document, new RDFXMLContext(), null);

        Map<String, BioPaxObject> objectsById = new HashMap<>();
        for (BioPaxObject bpObject : pathwayModel.getBiopaxObjects()) {
            objectsById.put(bpObject.getID(), bpObject);
        }
        Pathway outer = (Pathway) objectsById.get("http://example.org/test#Pathway1");
        assertNotNull(outer, "Pathway1 missing; IDs read: " + objectsById.keySet());
        assertSame(outer, pathwayModel.getTopLevelPathway(), "Top-level pathway");
        assertEquals(List.of(objectsById.get("http://example.org/test#BiochemicalReaction1"), objectsById.get("http://example.org/test#BiochemicalReaction2")),
                outer.getPathwayComponentInteraction(), "Interaction components of Pathway1");
        assertEquals(1, outer.getPathwayComponentPathway().size(), "Sub-pathways of Pathway1");
        assertEquals("http://example.org/test#Pathway2", outer.getPathwayComponentPathway().get(0).getID(), "Sub-pathway of Pathway1");

        PathwayStep pathwayStep = outer.getPathwayOrder().get(0);
        assertEquals(List.of(objectsById.get("http://example.org/test#BiochemicalReaction1"), objectsById.get("http://example.org/test#Catalysis1")),
                pathwayStep.getStepProcessInteraction(), "Step processes");
        assertTrue(pathwayStep.getStepProcessPathway().isEmpty(), "Step processes kept as sub-pathways: " + pathwayStep.getStepProcessPathway());
    }

    @Test
    public void uriResolutionTest() {
        // a base that carries a fragment, as Reactome's does
        assertEquals("http://www.reactome.org/biopax/97/5683177#Protein1",
                URIUtil.unAbbreviateURI("Protein1", "http://www.reactome.org/biopax/97/5683177#"));
        assertEquals("http://www.reactome.org/biopax/97/5683177#Protein1",
                URIUtil.unRelativizeURI("#Protein1", "http://www.reactome.org/biopax/97/5683177#"));
        // VCML's own base has none; its IDs must not change
        assertEquals("http://vcell.org/biopax/#Protein1", URIUtil.unAbbreviateURI("Protein1", "http://vcell.org/biopax/"));
        assertEquals("http://vcell.org/biopax/#Protein1", URIUtil.unRelativizeURI("#Protein1", "http://vcell.org/biopax/"));
        // absolute URIs pass through
        assertEquals("http://identifiers.org/x#y", URIUtil.unRelativizeURI("http://identifiers.org/x#y", "http://vcell.org/biopax/"));
    }

    @Test
    public void biopaxLevelDetectionTest() {
        Element level2Root = new Element("RDF", PathwayParseTest.RDF_NS);
        level2Root.addNamespaceDeclaration(Namespace.getNamespace("bp", PathwayIOUtil.BIOPAX_LEVEL2_NAMESPACE_URI));
        assertTrue(PathwayIOUtil.isBiopaxLevel2(level2Root), "Level 2 namespace not recognized");

        Element level3Root = new Element("RDF", PathwayParseTest.RDF_NS);
        level3Root.addNamespaceDeclaration(Namespace.getNamespace("bp", PathwayParseTest.BIOPAX_LEVEL3_NAMESPACE_URI));
        assertFalse(PathwayIOUtil.isBiopaxLevel2(level3Root), "Level 3 namespace taken for Level 2");

        // no BioPAX namespace at all: Level 3, the default
        assertFalse(PathwayIOUtil.isBiopaxLevel2(new Element("RDF", PathwayParseTest.RDF_NS)), "Undeclared level taken for Level 2");
    }

    @Test
    public void testXXEProtection_blocksExternalEntity() {

        String maliciousXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE foo [\n" +
                "  <!ELEMENT foo ANY >\n" +
                "  <!ENTITY xxe SYSTEM \"file:///etc/passwd\" >\n" +
                "]>\n" +
                "<foo>&xxe;</foo>";

        Reader reader = new StringReader(maliciousXml);

        try {
            Document doc = XmlUtil.readXML(reader, null, null, null);
            String content = doc.getRootElement().getText();

            // AI generated test, checks for vulnerabilities
            // If XXE is blocked, content should not contain sensitive data
            // It may be empty or contain literal "&xxe;" depending on parser behavior
            // If this assertion fails, it means:
            // - the content string contains either "root:" or "bin:"
            // - these are typical markers of external entity resolution, often from XML content
            // - it suggests that your parser did not properly block or sanitize external entities, which can lead to:
            //     - security vulnerabilities (e.g. XXE attacks)
            //     - unexpected file access or leakage
            //     - broken isolation in our data pipeline
            assertFalse(content.contains("root:") || content.contains("bin:"), "External entity was resolved!");
        } catch (RuntimeException e) {
            // Expected: parser may throw due to disallowed DOCTYPE
            assertTrue(e.getMessage().contains("DOCTYPE") || e.getMessage().contains("entity"));
        }
    }

    // -------------------------------------------------------------------------------------------------------------

    private static Document readReactomeLevel3Document() throws IOException {
        String xml = Resources.toString(Resources.getResource(PathwayParseTest.REACTOME_LEVEL3_RESOURCE), StandardCharsets.UTF_8);
        return XmlUtil.stringToXML(xml, null);
    }

    private static Map<String, Integer> countTopLevelElements(Element rootElement) {
        Map<String, Integer> counts = new TreeMap<>();
        for (Element child : rootElement.getChildren()) {
            if (null == child.getAttribute("ID", PathwayParseTest.RDF_NS)) {
                continue;   // owl:Ontology
            }
            counts.merge(child.getName(), 1, Integer::sum);
        }
        return counts;
    }

    private static Map<String, Integer> countClasses(PathwayModel pathwayModel) {
        Map<String, Integer> counts = new TreeMap<>();
        for (BioPaxObject bpObject : pathwayModel.getBiopaxObjects()) {
            counts.merge(bpObject.getClass().getSimpleName(), 1, Integer::sum);
        }
        return counts;
    }

}
