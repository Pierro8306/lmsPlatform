package pierro.lmsPlatform.service.judge;

import org.junit.jupiter.api.Test;
import pierro.lmsPlatform.entity.problem.CheckerMode;

import static org.junit.jupiter.api.Assertions.*;

class OutputCheckerTest {

    private final OutputChecker checker = new OutputChecker();

    @Test
    void whitespaceModeNormalizesTrailingWhitespaceLineEndingsAndTrailingBlankLines() {
        assertTrue(checker.check("1 2   \r\n3\t \r\n\r\n", "1 2\n3", CheckerMode.WHITESPACE, 0));
        assertTrue(checker.check("a\rb", "a\nb\n\n", CheckerMode.WHITESPACE, 0));
        assertTrue(checker.check(null, "  \n", CheckerMode.WHITESPACE, 0));

        assertFalse(checker.check("  1 2", "1 2", CheckerMode.WHITESPACE, 0));
        assertFalse(checker.check("1  2", "1 2", CheckerMode.WHITESPACE, 0));
        assertFalse(checker.check("1\n\n2", "1\n2", CheckerMode.WHITESPACE, 0));
    }

    @Test
    void tokenModeWithoutEpsilonIgnoresAllWhitespaceAndComparesTokensExactly() {
        assertTrue(checker.check("  1   2\t\n\n3\r\n", "1 2 3", CheckerMode.TOKEN, 0));
        assertTrue(checker.check("hello\tworld", "  hello\n\nworld  ", CheckerMode.TOKEN, 0));
        assertTrue(checker.check("", "   \n\t ", CheckerMode.TOKEN, 0));
        assertTrue(checker.check(null, "", CheckerMode.TOKEN, 0));

        assertFalse(checker.check("1 2", "1 2 3", CheckerMode.TOKEN, 0));
        assertFalse(checker.check("007", "7", CheckerMode.TOKEN, 0));
        assertFalse(checker.check("1.00", "1.0", CheckerMode.TOKEN, 0));
        assertFalse(checker.check("Hello", "hello", CheckerMode.TOKEN, 0));

        // Giá trị epsilon không hợp lệ khi gọi trực tiếp sẽ rơi về so chuỗi token chính xác
        assertFalse(checker.check("1.0000001", "1.0", CheckerMode.TOKEN, Double.NaN));
        assertFalse(checker.check("1.0000001", "1.0", CheckerMode.TOKEN, -1.0));
    }

    @Test
    void tokenModeWithEpsilonHandlesFloatsAndExactIntegers() {
        assertTrue(checker.check("1e-7", "0", CheckerMode.TOKEN, 1e-6));
        assertTrue(checker.check("1000000.5", "1000000.0", CheckerMode.TOKEN, 1e-6));
        assertTrue(checker.check("1.0000005  2.0", "1.0\n2.0000001", CheckerMode.TOKEN, 1e-6));
        assertTrue(checker.check("+5 007 -0", "5 7 0", CheckerMode.TOKEN, 1e-6));
        assertTrue(checker.check("5", "5.0", CheckerMode.TOKEN, 1e-6));

        assertFalse(checker.check("1000002.0", "1000000.0", CheckerMode.TOKEN, 1e-6));
        assertFalse(checker.check("1", "2", CheckerMode.TOKEN, 10.0));
        assertFalse(checker.check("NaN", "0", CheckerMode.TOKEN, 1e-6));
        assertFalse(checker.check("Infinity", "1e308", CheckerMode.TOKEN, 1e-6));
        assertFalse(checker.check("1.0d", "1.0", CheckerMode.TOKEN, 1e-6));
        assertFalse(checker.check("0x1.0p0", "1.0", CheckerMode.TOKEN, 1e-6));
    }

    @Test
    void strictModeRequiresExactCharacterMatch() {
        assertTrue(checker.check("  a\n\nb \n", "  a\n\nb \n", CheckerMode.STRICT, 0));
        assertTrue(checker.check(null, "", CheckerMode.STRICT, 0));

        assertFalse(checker.check("a ", "a", CheckerMode.STRICT, 0));
        assertFalse(checker.check(" a", "a", CheckerMode.STRICT, 0));
        assertFalse(checker.check("a\n", "a", CheckerMode.STRICT, 0));
        assertFalse(checker.check("a\r\nb", "a\nb", CheckerMode.STRICT, 0));
        assertFalse(checker.check("a\n\nb", "a\nb", CheckerMode.STRICT, 0));
    }

    @Test
    void legacyThreeArgCheckPreservesBehavior() {
        assertTrue(checker.check("1 2   \r\n", "1 2", 0));
        assertFalse(checker.check("1  2", "1 2", 0));
        assertTrue(checker.check("1.0000005  2", "1.0\n2", 1e-6));
    }
}
