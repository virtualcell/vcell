package cbit.vcell.client.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Hashtable;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.ApiException;

@Tag("Fast")
public class SaveFollowUpTasksTest {

	@Test
	public void describeFailureListsEachCauseInTurn() {
		Exception failure = new IllegalStateException("could not save", new java.sql.SQLException("value too large"));
		assertEquals("IllegalStateException-could not save\nSQLException-value too large\n", ClientTaskDispatcher.describeFailure(failure));
		assertEquals("RuntimeException-\n", ClientTaskDispatcher.describeFailure(new RuntimeException()), "a missing message reads as empty");
	}

	@Test
	public void aServerThatIsNotAnsweringSaysSo() {
		String page = "<html>\n<head><title>503 Service Temporarily Unavailable</title></head>\n<body>nginx</body>\n</html>";
		ApiException gateway = new ApiException("getMappedUser call failed with: 503 - " + page, 503, null, page);
		assertEquals("The VCell server is not answering right now (503 Service Temporarily Unavailable). It may be restarting or busy: "
				+ "please try again in a few minutes.\n", ClientTaskDispatcher.describeFailure(gateway));
		assertEquals("The VCell server answered 404 Not Found.\n", ClientTaskDispatcher.describeFailure(
				new ApiException("call failed", 404, null, "<html><title>404 Not Found</title></html>")), "another status, by its page's title");
		assertEquals("RuntimeException-wrapped\n", ClientTaskDispatcher.describeFailure(new RuntimeException("wrapped", new ApiException("no status"))),
				"with no status, the causes around it say it");
	}

	@Test
	public void offerFileSaveRunsAfterAFailureButNotAfterACancel() {
		OfferFileSaveOnSaveFailure offer = new OfferFileSaveOnSaveFailure();
		assertFalse(offer.skipIfAbort(), "it has to run once a save step has failed");
	}

	@Test
	public void offerFileSaveDoesNothingWhenTheSaveSucceeded() {
		Hashtable<String, Object> hash = new Hashtable<>();
		new OfferFileSaveOnSaveFailure().run(hash);
		assertTrue(hash.isEmpty(), "nothing shown, nothing scheduled");
	}

	@Test
	public void offerFileSaveLeavesTheUsualPopupWithoutAModelWindow() {
		Hashtable<String, Object> hash = new Hashtable<>();
		RuntimeException failure = new RuntimeException("database unavailable");
		hash.put(ClientTaskDispatcher.TASK_ABORTED_BY_ERROR, failure);
		new OfferFileSaveOnSaveFailure().run(hash);
		assertSame(failure, hash.get(ClientTaskDispatcher.TASK_ABORTED_BY_ERROR), "still there for the dispatcher's own error popup");
	}

	@Test
	public void exportAfterSaveOnlyRunsAfterASuccessfulSave() {
		ExportAfterSave exportAfterSave = new ExportAfterSave();
		assertEquals(true, exportAfterSave.skipIfAbort(), "skipped when the save failed");
		Hashtable<String, Object> hash = new Hashtable<>();
		exportAfterSave.run(hash); // no model window: nothing to export
		assertTrue(hash.isEmpty(), "no export scheduled");
	}
}
