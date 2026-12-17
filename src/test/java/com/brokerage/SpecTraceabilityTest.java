package com.brokerage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Requirements traceability, checked by the build: every active rule and acceptance
 * criterion in the spec is named by a test, and tests name only ids the spec has.
 *
 */
@DisplayName("Spec traceability")
class SpecTraceabilityTest {

    private static final Path SPEC = Path.of("docs/spec.md");
    private static final Path TEST_SOURCES = Path.of("src/test/java");
    private static final String OWN_SOURCE = SpecTraceabilityTest.class.getSimpleName() + ".java";

    private static final Pattern ACTIVE_RULE = Pattern.compile("^- \\*\\*(BR-\\d+)\\.", Pattern.MULTILINE);
    private static final Pattern ACTIVE_CRITERION = Pattern.compile("^\\| (AC-\\d+) \\|", Pattern.MULTILINE);
    private static final Pattern STRING_LITERAL = Pattern.compile("\"\"\"[\\s\\S]*?\"\"\"|\"(?:[^\"\\\\\\n]|\\\\.)*\"");
    private static final Pattern ID = Pattern.compile("\\b(?:BR|AC)-\\d+\\b");

    private static final Comparator<String> SPEC_ORDER = Comparator
            .comparing((String id) -> id.startsWith("AC-"))
            .thenComparingInt(id -> Integer.parseInt(id.substring(id.indexOf('-') + 1)));

    @Test
    @DisplayName("every active rule and acceptance criterion is named by a test")
    void everySpecIdIsNamedByATest() {
        Set<String> specIds = activeSpecIds(read(SPEC));
        assertThat(specIds).as("ids found in %s; has its format changed?", SPEC).isNotEmpty();

        Set<String> missing = sorted(specIds);
        missing.removeAll(citedIdsInTestSources());
        assertThat(missing).as("ids in %s that no test names; add a test that cites each one", SPEC).isEmpty();
    }

    @Test
    @DisplayName("tests name only ids that are active in the spec")
    void testsNameOnlyActiveIds() {
        Set<String> unknown = sorted(citedIdsInTestSources());
        unknown.removeAll(activeSpecIds(read(SPEC)));
        assertThat(unknown).as("ids that tests name but %s doesn't have, or has removed", SPEC).isEmpty();
    }

    @Nested
    @DisplayName("How ids are read")
    class Parsing {

        @Test
        @DisplayName("a removed rule or criterion is not active")
        void removedIdsAreNotActive() {
            String spec = """
                    - **BR-1.** A rule.
                    - ~~BR-2~~ Removed by CP-0003.
                    | AC-1 | given | when | then |
                    | ~~AC-2~~ | Removed by CP-0003. |
                    Prose that mentions BR-3 and AC-3.
                    """;

            assertThat(activeSpecIds(spec)).containsExactly("BR-1", "AC-1");
        }

        @Test
        @DisplayName("only ids inside string literals and text blocks count, not ids in comments")
        void onlyStringLiteralsCount() {
            String source = "// BR-1 is only mentioned in a comment\n"
                    + "@DisplayName(\"BR-2: a test name\")\n"
                    + "Arguments.of(\"AC-3: a parameterized case\", body(\"\\\"THYAO\\\"\"))\n"
                    + "String json = \"\"\"\n    AC-4 inside a text block\n    \"\"\";\n";

            assertThat(citedIds(source)).containsExactly("BR-2", "AC-3", "AC-4");
        }
    }

    static Set<String> activeSpecIds(String spec) {
        Set<String> ids = sorted(Set.of());
        collect(ACTIVE_RULE.matcher(spec), 1, ids);
        collect(ACTIVE_CRITERION.matcher(spec), 1, ids);
        return ids;
    }

    static Set<String> citedIds(String javaSource) {
        Set<String> ids = sorted(Set.of());
        Matcher literal = STRING_LITERAL.matcher(javaSource);
        while (literal.find()) {
            collect(ID.matcher(literal.group()), 0, ids);
        }
        return ids;
    }

    private static Set<String> citedIdsInTestSources() {
        try (Stream<Path> files = Files.walk(TEST_SOURCES)) {
            Set<String> ids = sorted(Set.of());
            files.filter(file -> file.toString().endsWith(".java"))
                    .filter(file -> !file.getFileName().toString().equals(OWN_SOURCE))
                    .forEach(file -> ids.addAll(citedIds(read(file))));
            return ids;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void collect(Matcher matcher, int group, Set<String> into) {
        while (matcher.find()) {
            into.add(matcher.group(group));
        }
    }

    private static Set<String> sorted(Set<String> ids) {
        Set<String> result = new TreeSet<>(SPEC_ORDER);
        result.addAll(ids);
        return result;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
