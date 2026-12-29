package edu.hm.hafner.coverage.registry;

import static org.assertj.core.api.Assertions.*;

import edu.hm.hafner.coverage.CoverageParser.ParsingException;
import edu.hm.hafner.coverage.CoverageParser.ProcessingMode;
import edu.hm.hafner.coverage.parser.JunitParser;
import edu.hm.hafner.coverage.parser.PitestParser;
import edu.hm.hafner.coverage.registry.ParserRegistry.CoverageParserType;
import edu.hm.hafner.util.FilteredLog;
import java.io.StringReader;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.DefaultLocale;

class ParserRegistryTest {
    @Test
    void shouldCreateSomeParsers() {
        var registry = new ParserRegistry();

        for (var parserType : CoverageParserType.values()) {
            var parser = registry.get(parserType.name(), ProcessingMode.FAIL_FAST);
            assertThat(parser).isNotNull();
            assertThat(parser.getClass().toString()).containsIgnoringCase(Strings.CS.remove(parserType.name(), "_"));

            var log = new FilteredLog();

            assertThatExceptionOfType(ParsingException.class)
                    .isThrownBy(() -> parser.parse(new StringReader(StringUtils.EMPTY), "empty.file", log));
        }
    }

    @Test
    void shouldThrowExceptionForNotSupportedTypes() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ParserRegistry().get("UNKNOWN", ProcessingMode.FAIL_FAST))
                .withMessageContaining("Unknown parser name: UNKNOWN");
    }

    @Test
    @DefaultLocale("tr-TR")
    void shouldFindParserIndependentlyOfDefaultLocale() {
        var registry = new ParserRegistry();

        assertThat(registry.get("pit", ProcessingMode.FAIL_FAST)).isInstanceOf(PitestParser.class);
        assertThat(registry.get("junit", ProcessingMode.FAIL_FAST)).isInstanceOf(JunitParser.class);
    }
}
