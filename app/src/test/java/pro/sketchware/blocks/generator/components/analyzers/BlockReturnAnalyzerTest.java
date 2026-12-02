package pro.sketchware.blocks.generator.components.analyzers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BlockReturnAnalyzerTest {

    @Test
    public void conditionalBreakInSwitchCaseMarksMissingReturn() {
        BlockReturnAnalyzer analyzer = new BlockReturnAnalyzer();
        String codeWithConditionalBreak =
                "switch (x) {\n" +
                "    case 1:\n" +
                "        if (cond) {\n" +
                "            break;\n" +
                "        }\n" +
                "        return 1;\n" +
                "    default:\n" +
                "        return 0;\n" +
                "}\n";
        assertTrue(analyzer.hasAnyMissingReturn(codeWithConditionalBreak));

        String alwaysReturning =
                "switch (x) {\n" +
                "    case 1:\n" +
                "        return 1;\n" +
                "    default:\n" +
                "        return 0;\n" +
                "}\n";
        assertFalse(analyzer.hasAnyMissingReturn(alwaysReturning));
    }
}
