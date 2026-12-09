package cbit.vcell.client.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Calendar;
import java.util.Date;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.PublicationInfo;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument.VCDocumentType;

/** The publication a model window's status bar adds to its owner: the title, shortened if long, and the year. */
@Tag("Fast")
public class PublicationTextTest {

	private static PublicationInfo publication(String title, Date date) {
		return new PublicationInfo(new KeyValue("1"), new KeyValue("2"), title, new String[] {"An author"}, "A citation", null, null, null,
				VCDocumentType.BIOMODEL_DOC, new User("someone", new KeyValue("3")), date);
	}

	private static Date year(int year) {
		Calendar calendar = Calendar.getInstance();
		calendar.clear();
		calendar.set(year, Calendar.MARCH, 1);
		return calendar.getTime();
	}

	@Test
	public void titleAndYear() {
		assertEquals("Calcium waves in cardiac myocytes (2019)", DocumentWindow.publicationText(PublicationTextTest.publication("Calcium waves in cardiac myocytes", PublicationTextTest.year(2019))));
	}

	@Test
	public void aLongTitleIsShortened() {
		String title = "The Influence of OAT1 Density and Functionality on Indoxyl Sulfate Transport in the Human Proximal Tubule";
		assertEquals("The Influence of OAT1 Density and Functionality on Indoxyl S… (2021)",
				DocumentWindow.publicationText(PublicationTextTest.publication(title, PublicationTextTest.year(2021))));
	}

	@Test
	public void noDateOrTitle() {
		assertEquals("A paper", DocumentWindow.publicationText(PublicationTextTest.publication("A paper", null)));
		assertEquals("Untitled publication (2020)", DocumentWindow.publicationText(PublicationTextTest.publication(" ", PublicationTextTest.year(2020))));
	}
}
