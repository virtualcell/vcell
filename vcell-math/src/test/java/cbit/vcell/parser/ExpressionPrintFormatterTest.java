package cbit.vcell.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Fast")
public class ExpressionPrintFormatterTest {

	private static Dimension size(String expression) throws Exception {
		Graphics2D graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
		try {
			graphics.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 12));
			return new ExpressionPrintFormatter(new Expression(expression)).getSize(graphics);
		} finally {
			graphics.dispose();
		}
	}

	private static int lineHeight() {
		Graphics2D graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
		try {
			graphics.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 12));
			return graphics.getFontMetrics().getMaxAscent() + graphics.getFontMetrics().getMaxDescent();
		} finally {
			graphics.dispose();
		}
	}

	@Test
	public void wholeNumbersDropTheirPointZero() throws Exception {
		assertEquals("2", ExpressionPrintFormatter.numberText(new ASTFloatNode(2.0)));
		assertEquals("-3", ExpressionPrintFormatter.numberText(new ASTFloatNode(-3.0)));
		assertEquals(new ASTFloatNode(0.5).infixString(SimpleNode.LANGUAGE_DEFAULT), ExpressionPrintFormatter.numberText(new ASTFloatNode(0.5)));
		assertEquals(new ASTFloatNode(1e20).infixString(SimpleNode.LANGUAGE_DEFAULT), ExpressionPrintFormatter.numberText(new ASTFloatNode(1e20)),
				"too large to show as a whole number");
	}

	@Test
	public void anExponentIsASuperscriptNotALineAbove() throws Exception {
		int line = ExpressionPrintFormatterTest.lineHeight();
		assertTrue(ExpressionPrintFormatterTest.size("x^3").height < line * 3 / 2, "x³ stays about one line tall");
		assertTrue(ExpressionPrintFormatterTest.size("pow(x, 3)").height < line * 3 / 2, "pow(x, 3) too");
		assertTrue(ExpressionPrintFormatterTest.size("exp(-k * t)").height < line * 3 / 2, "and e to a power");
		assertTrue(ExpressionPrintFormatterTest.size("x^3").width < ExpressionPrintFormatterTest.size("x * 3").width,
				"a bare base takes no parentheses, and its exponent is small");
	}

	@Test
	public void aBaseInItsOwnParenthesesGetsNoMore() throws Exception {
		int sum = ExpressionPrintFormatterTest.size("a + b").width;
		int sumSquared = ExpressionPrintFormatterTest.size("(a + b)^2").width;
		int productSquared = ExpressionPrintFormatterTest.size("(a * b)^2").width;
		int product = ExpressionPrintFormatterTest.size("a * b").width;
		assertTrue(sumSquared - sum < productSquared - product, "a sum draws its own parentheses; a product needs them added");
	}
}
