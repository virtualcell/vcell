package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import cbit.vcell.client.desktop.ACLState;
import cbit.vcell.server.DocumentAccessSetting;

/**
 * The Publish menu's text and link (docs/api-v2-database-families-design.md §4.1), and the permissions dialog's
 * state to and from the access setting the desktop reads and replaces.
 */
@Tag("Fast")
public class PublicationWorkflowTest {

    @Test
    public void thePublicationsPagesAreOnTheApiHost() throws Exception {
        assertEquals("https://vcell.cam.uchc.edu/publications",
                PublicationWorkflow.publicationsUri("vcell.cam.uchc.edu", 443, false).toString());
        assertEquals("https://vcell-dev.cam.uchc.edu/publications",
                PublicationWorkflow.publicationsUri("vcell-dev.cam.uchc.edu", null, false).toString());
        assertEquals("http://localhost:9000/publications", PublicationWorkflow.publicationsUri("localhost", 9000, true).toString());
    }

    @Test
    public void theExplanationNamesTheStepsAndTheVersion() {
        Version version = new Version(new KeyValue("233648465"), "Calcium wave", new User("jdoe", new KeyValue("1")),
                new GroupAccessNone(), null, null, new Date(0), VersionFlag.Current, null);
        String text = PublicationWorkflow.explanation(new BioModelInfo(version, (String) null, null));
        assertTrue(text.contains("'Calcium wave'") && text.contains("BioModel ID 233648465"), text);
        assertTrue(text.contains("Permissions... > Public") && text.contains("Archive") && text.contains("curator"), text);
        assertTrue(PublicationWorkflow.explanation(null).contains("a model"));
    }

    @Test
    public void theDialogStateRoundTripsThroughTheAccessSetting() {
        DocumentAccessSetting shared = new DocumentAccessSetting(DocumentAccessSetting.Visibility.SHARED, List.of("asmith", "bwong"), "\"t\"");
        ACLState state = ACLState.fromSetting(shared);
        assertEquals(ACLState.ACLType.ACL, state.getAclType());
        assertEquals(List.of("asmith", "bwong"), state.getAccessList());
        assertEquals(shared, state.toSetting("\"t\""), "the tag of the read goes back with the change");
        assertEquals(DocumentAccessSetting.publicAccess().withETag("\"t\""), ACLState.fromSetting(DocumentAccessSetting.publicAccess()).toSetting("\"t\""));
        assertEquals(DocumentAccessSetting.privateAccess(), ACLState.fromSetting(DocumentAccessSetting.privateAccess()).toSetting(null));
        assertEquals(DocumentAccessSetting.Visibility.PRIVATE, state.removeUserFromACL("asmith").removeUserFromACL("bwong").toSetting(null).visibility(),
                "a list of no users is private, as the dialog always treated it");
    }
}
