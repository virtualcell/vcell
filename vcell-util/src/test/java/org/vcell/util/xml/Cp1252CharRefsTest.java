package org.vcell.util.xml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

@Tag("Fast")
public class Cp1252CharRefsTest {

	/** Superscript minus and six, Greek mu, CJK, an emoji (a surrogate pair). */
	private static final String OUTSIDE = "10\u207B\u2076 \u03BCm \u4E2D \uD83D\uDE00";
	/** Every character here is in Windows-1252, including the 0x80-0x9F ones Latin-1 lacks. */
	private static final String INSIDE = "plain <&> \u00B5\u00B2\u00B3\u00E9\u00BF \u2013\u2014\u2122\u20AC\u0152\u201C\u201D";

	@Test
	public void cp1252TextIsReturnedAsTheSameInstance() {
		String ascii = "<vcml><a name=\"x\">text &amp; more</a></vcml>";
		assertSame(ascii, Cp1252CharRefs.escape(ascii));
		String cp1252 = "<t>" + INSIDE + "</t>";
		assertSame(cp1252, Cp1252CharRefs.escape(cp1252));
		assertSame("", Cp1252CharRefs.escape(""));
		assertNull(Cp1252CharRefs.escape(null));
	}

	@Test
	public void charactersOutsideCp1252BecomeDecimalReferences() {
		assertEquals("10&#8315;&#8310; &#956;m &#20013; &#128512;", Cp1252CharRefs.escape(OUTSIDE));
		assertEquals("\u00B5 &#956; \u00B5", Cp1252CharRefs.escape("\u00B5 \u03BC \u00B5"));
	}

	@Test
	public void theResultIsAllCp1252() {
		CharsetEncoder cp1252 = Charset.forName("windows-1252").newEncoder();
		String escaped = Cp1252CharRefs.escape(INSIDE + OUTSIDE);
		assertTrue(cp1252.canEncode(escaped), escaped);
		assertTrue(Cp1252CharRefs.isCp1252(escaped));
		assertFalse(Cp1252CharRefs.isCp1252(OUTSIDE));
		assertTrue(Cp1252CharRefs.isCp1252(INSIDE));
	}

	/** The table agrees with the JDK's encoder for every BMP character. */
	@Test
	public void isCp1252AgreesWithTheJdkEncoder() {
		CharsetEncoder cp1252 = Charset.forName("windows-1252").newEncoder();
		for (int c = 0; c <= 0xFFFF; c++) {
			assertEquals(cp1252.canEncode((char) c), Cp1252CharRefs.isCp1252((char) c), "U+" + Integer.toHexString(c));
		}
	}

	/** Characters no XML document can hold are passed through, not turned into references a parser would reject. */
	@Test
	public void nonXmlCharactersArePassedThrough() {
		assertEquals("a\uD83Db &#8315;", Cp1252CharRefs.escape("a\uD83Db \u207B"));
		assertEquals("a\uDE00", Cp1252CharRefs.escape("a\uDE00"));
		assertEquals("\uFFFE\uFFFF &#65533; &#64976;", Cp1252CharRefs.escape("\uFFFE\uFFFF \uFFFD \uFDD0"));
	}

	/** A parser turns the references back into the original text, in element text and in attribute values. */
	@Test
	public void aParserDecodesTheReferences() throws Exception {
		String text = INSIDE + OUTSIDE;
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><vcml><a note=\"" + text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
				+ "\">" + text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</a></vcml>";
		String escaped = Cp1252CharRefs.escape(xml);
		Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(escaped)));
		assertEquals(text, doc.getDocumentElement().getFirstChild().getTextContent());
		assertEquals(text, ((org.w3c.dom.Element) doc.getDocumentElement().getFirstChild()).getAttribute("note"));
	}
}
