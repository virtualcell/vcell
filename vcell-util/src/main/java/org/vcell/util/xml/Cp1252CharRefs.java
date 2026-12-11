package org.vcell.util.xml;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;

/**
 * Makes XML text safe to store in a database whose character set is Windows-1252.
 *
 * <p>The shared Oracle database is {@code WE8MSWIN1252}: its VARCHAR2 and CLOB columns hold only the
 * characters of Windows-1252. Oracle replaces every other character on write, with an inverted question
 * mark or a "best-fit" lookalike (a superscript digit becomes a plain digit), and the original text is
 * gone. {@link #escape(String)} writes each such character as an XML numeric character reference
 * ({@code &#8315;}), which every XML parser turns back into the character, so an XML document survives
 * the column unchanged in meaning.
 *
 * <p>Text made only of Windows-1252 characters is returned as the same instance, so ASCII and
 * Windows-1252 documents are stored byte for byte as before.
 *
 * <p>Use it only on XML documents. A reference is markup: in element text and attribute values a parser
 * decodes it; inside a comment, a CDATA section or a processing instruction it stays as the literal text
 * {@code &#NNN;} (still better than the replacement character the column would store). It must not be
 * applied to text that is not read back by an XML parser, which would keep the reference as text.
 */
public final class Cp1252CharRefs {

	private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

	/** Whether Windows-1252 has each of U+0000..U+2FFF; it has nothing above U+2122, so the rest are false. */
	private static final boolean[] ENCODABLE = new boolean[0x3000];

	static {
		CharsetEncoder encoder = WINDOWS_1252.newEncoder();
		for (char c = 0; c < ENCODABLE.length; c++) {
			ENCODABLE[c] = encoder.canEncode(c);
		}
	}

	private Cp1252CharRefs() {
	}

	/**
	 * @param ch a UTF-16 code unit
	 * @return true if Windows-1252 has the character, so a WE8MSWIN1252 column keeps it
	 */
	public static boolean isCp1252(char ch) {
		return ch < ENCODABLE.length && ENCODABLE[ch];
	}

	/**
	 * @param text any text, may be null
	 * @return true if every character of {@code text} is a Windows-1252 character (true for null)
	 */
	public static boolean isCp1252(CharSequence text) {
		if (text == null) {
			return true;
		}
		for (int i = 0; i < text.length(); i++) {
			if (!isCp1252(text.charAt(i))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Writes every character that Windows-1252 lacks as a decimal XML numeric character reference.
	 * A supplementary character (a surrogate pair, e.g. an emoji) becomes one reference to its code point.
	 * The input is expected to be XML text (as JDOM writes it): characters no XML document may contain, an
	 * unpaired surrogate or U+FFFE/U+FFFF, are left as they are, because a reference to them would make the
	 * document unparseable.
	 *
	 * @param xml an XML document or fragment, may be null
	 * @return {@code xml} itself if it holds only Windows-1252 characters, otherwise an escaped copy
	 */
	public static String escape(String xml) {
		if (xml == null) {
			return null;
		}
		int first = 0;
		final int length = xml.length();
		while (first < length && isCp1252(xml.charAt(first))) {
			first++;
		}
		if (first == length) {
			return xml;
		}
		StringBuilder sb = new StringBuilder(length + 64);
		sb.append(xml, 0, first);
		for (int i = first; i < length; i++) {
			char ch = xml.charAt(i);
			if (isCp1252(ch)) {
				sb.append(ch);
			} else if (Character.isHighSurrogate(ch) && i + 1 < length && Character.isLowSurrogate(xml.charAt(i + 1))) {
				sb.append("&#").append(Character.toCodePoint(ch, xml.charAt(i + 1))).append(';');
				i++;
			} else if (Character.isSurrogate(ch) || ch == '\uFFFE' || ch == '\uFFFF') {
				sb.append(ch);
			} else {
				sb.append("&#").append((int) ch).append(';');
			}
		}
		return sb.toString();
	}
}
