package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.integration.Pages.Block;

/**
 * Ties every block of the documentation to where it comes from, without a database. With the
 * {@code Docs*Test} classes, which compare the library's output with the pages, a page cannot drift
 * from the library, nor from its test, without failing the build:
 *
 * <ul>
 * <li>a {@code java} block is a region of a test, which compiles and runs;
 * <li>a {@code text} block is read by a test, which compares it with what the library printed;
 * <li>an {@code sql} block is made of lines of the fixtures;
 * <li>anything else is marked {@code untested}, so the exception shows in review.
 * </ul>
 */
class DocsPagesTest {

	private final List<Block> blocks = Pages.blocks();

	@Test
	@DisplayName("every block of a page says where it comes from")
	void every_block_is_named() {
		List<String> unnamed = blocks.stream().filter(b -> b.name() == null)
				.map(b -> b.where() + " (" + b.language() + ")").toList();

		assertThat(unnamed)
				.as("blocks without <!-- snippet: ... -->: name the test region, the test that reads it, "
						+ "'fixture' for SQL, or '" + Pages.UNTESTED + "'")
				.isEmpty();
	}

	@Test
	@DisplayName("a java block is a region of a test, as it is")
	void java_blocks_are_regions() {
		Map<String, String> regions = Pages.regions();
		List<String> problems = new ArrayList<>();
		for (Block block : named("java")) {
			String region = regions.get(block.name());
			if (region == null) {
				problems.add(block.where() + ": no test has the region " + block.name());
			} else if (!region.equals(Pages.dedent(block.text().lines().toList()))) {
				problems.add(block.where() + ": differs from the region " + block.name() + "\n--- page\n"
						+ block.text() + "\n--- test\n" + region);
			}
		}
		assertThat(problems).isEmpty();
	}

	@Test
	@DisplayName("a block of the README that a marker names is a region of a test, as it is")
	void readme_blocks_are_regions() {
		Map<String, String> regions = Pages.regions();
		List<Block> named = Pages.readmeBlocks();
		List<String> problems = new ArrayList<>();
		for (Block block : named) {
			String region = regions.get(block.name());
			if (region == null) {
				problems.add(block.where() + ": no test has the region " + block.name());
			} else if (!region.equals(Pages.dedent(block.text().lines().toList()))) {
				problems.add(block.where() + ": differs from the region " + block.name() + "\n--- README\n"
						+ block.text() + "\n--- test\n" + region);
			}
		}
		assertThat(named).as("the README's mocking example is checked").isNotEmpty();
		assertThat(problems).isEmpty();
	}

	@Test
	@DisplayName("a text block is compared by a test with what the library printed")
	void text_blocks_are_read_by_a_test() {
		String sources = Pages.testSources();
		List<String> unread = named("text").stream()
				.filter(b -> !sources.contains("\"" + b.page() + "#" + b.name() + "\""))
				.map(b -> b.where() + ": no test reads " + b.page() + "#" + b.name())
				.toList();

		assertThat(unread).isEmpty();
	}

	@Test
	@DisplayName("an sql block is made of lines of the fixtures")
	void sql_blocks_come_from_the_fixtures() {
		Set<String> fixture = new HashSet<>(Pages.fixtureLines());
		List<String> problems = new ArrayList<>();
		for (Block block : blocks) {
			if (!block.language().equals("sql") || Pages.UNTESTED.equals(block.name())) {
				continue;
			}
			if (!Pages.FIXTURE.equals(block.name())) {
				problems.add(block.where() + ": an sql block is named '" + Pages.FIXTURE + "'");
				continue;
			}
			Arrays.stream(block.text().split("\n")).map(Pages::sqlLine)
					.filter(l -> !l.isEmpty() && !l.equals("/") && !fixture.contains(l))
					.forEach(l -> problems.add(block.where() + ": not in the fixtures: " + l));
		}
		assertThat(problems).isEmpty();
	}

	@Test
	@DisplayName("every region of a test is shown on a page")
	void every_region_is_shown() {
		Set<String> shown = new HashSet<>(named("java").stream().map(Block::name).toList());
		List<String> unused = Pages.regions().keySet().stream().filter(r -> !shown.contains(r)).toList();

		assertThat(unused).as("regions that no page shows").isEmpty();
	}

	@Test
	@DisplayName("names are unique on each page")
	void names_are_unique() {
		Set<String> seen = new HashSet<>();
		List<String> repeated = blocks.stream()
				.filter(b -> b.name() != null && !b.name().equals(Pages.UNTESTED) && !b.name().equals(Pages.FIXTURE))
				.filter(b -> !b.language().equals("java"))
				.map(b -> b.page() + "#" + b.name())
				.filter(ref -> !seen.add(ref))
				.toList();

		assertThat(repeated).isEmpty();
	}

	@Test
	@DisplayName("every page is in the site's navigation, which the site's build does not check")
	void every_page_is_in_the_navigation() throws IOException {
		String site = Files.readString(Path.of("..", "zensical.toml"), StandardCharsets.UTF_8);
		try (Stream<Path> pages = Files.list(Pages.DOCS)) {
			List<String> missing = pages.map(p -> p.getFileName().toString())
					.filter(name -> name.endsWith(".md") && !site.contains("\"" + name + "\""))
					.sorted()
					.toList();

			assertThat(missing).as("pages that zensical.toml does not list in nav").isEmpty();
		}
	}

	private List<Block> named(String language) {
		return blocks.stream()
				.filter(b -> b.language().equals(language) && b.name() != null && !b.name().equals(Pages.UNTESTED))
				.toList();
	}

	private static final java.util.regex.Pattern ITEM = java.util.regex.Pattern.compile("^(\\s*)(-|\\d+\\.) \\S");
	private static final java.util.regex.Pattern FENCE = java.util.regex.Pattern.compile("^\\s*```");

	@Test
	@DisplayName("a list item has a blank line before it after an item of more than one block, or right after its item's"
			+ " text: the site, unlike GitHub, would read it as text of the paragraph above, a hyphen in a sentence")
	void list_items_are_not_read_as_text() throws IOException {
		List<String> problems = new ArrayList<>();
		List<Path> pages = new ArrayList<>();
		pages.add(Path.of("..", Pages.README));
		try (Stream<Path> walk = Files.walk(Pages.DOCS)) {
			walk.filter(p -> p.toString().endsWith(".md") && !p.toString().contains("/api/")).sorted().forEach(pages::add);
		}
		for (Path page : pages) {
			List<String> lines = Files.readAllLines(page, StandardCharsets.UTF_8);
			Map<Integer, Boolean> loose = new java.util.HashMap<>();
			boolean fence = false;
			boolean afterBlank = false;
			for (int n = 0; n < lines.size(); n++) {
				String line = lines.get(n);
				String above = n == 0 ? "" : lines.get(n - 1);
				if (FENCE.matcher(line).find()) {
					fence = !fence;
				}
				java.util.regex.Matcher item = fence ? null : ITEM.matcher(line);
				if (item != null && item.find()) {
					int indent = item.group(1).length();
					boolean nested = indent > 0 && !above.isBlank() && !ITEM.matcher(above).find()
							&& !FENCE.matcher(above).find() && above.length() - above.stripLeading().length() == indent;
					if (((loose.getOrDefault(indent, false) || afterBlank) && !above.isBlank()) || nested) {
						problems.add(page + ":" + (n + 1) + ": no blank line before " + line.strip());
					}
					loose.keySet().removeIf(i -> i > indent);
					loose.put(indent, false);
					afterBlank = false;
				} else if (!fence && line.isBlank()) {
					loose.replaceAll((i, v) -> true);
				} else if (!fence && n > 0 && above.isBlank()) {
					afterBlank = true;
					if (!line.startsWith(" ")) {
						// text at the margin, after a blank line, ends the lists
						loose.clear();
					}
				}
			}
		}
		assertThat(problems).isEmpty();
	}

	@Test
	@DisplayName("the README and the documentation's home show the same summary of compatibility, the docs/compatibility.md"
			+ " page keeping the details")
	void readme_and_home_show_the_same_summary_of_compatibility() throws IOException {
		String readme = runsOn(Path.of("..", Pages.README)).replace("](docs/", "](");
		String home = runsOn(Pages.DOCS.resolve("README.md"));

		assertThat(home).as("docs/README.md, between <!-- runs-on --> and <!-- end: runs-on -->, against the README")
				.isEqualTo(readme);
	}

	/** The text between {@code <!-- runs-on -->} and {@code <!-- end: runs-on -->}. */
	private static String runsOn(Path page) throws IOException {
		String text = Files.readString(page, StandardCharsets.UTF_8);
		int start = text.indexOf("<!-- runs-on -->\n");
		int end = text.indexOf("<!-- end: runs-on -->");
		assertThat(start).as(page + " marks its summary of compatibility with <!-- runs-on -->").isNotNegative();
		assertThat(end).as(page + " ends its summary of compatibility with <!-- end: runs-on -->").isGreaterThan(start);
		return text.substring(start, end);
	}

	@Test
	@DisplayName("every row of a table has as many cells as its header: a row with more shows its last cells as loose text,"
			+ " and one with fewer leaves its last column empty")
	void table_rows_have_the_header_cells() throws IOException {
		List<String> problems = new ArrayList<>();
		List<Path> pages = new ArrayList<>();
		pages.add(Path.of("..", Pages.README));
		try (Stream<Path> walk = Files.walk(Pages.DOCS)) {
			walk.filter(p -> p.toString().endsWith(".md") && !p.toString().contains("/api/")).sorted().forEach(pages::add);
		}
		for (Path page : pages) {
			List<String> lines = Files.readAllLines(page, StandardCharsets.UTF_8);
			int header = -1;
			boolean fence = false;
			for (int n = 0; n < lines.size(); n++) {
				String line = lines.get(n);
				if (FENCE.matcher(line).find()) {
					fence = !fence;
				}
				if (fence || !line.startsWith("|")) {
					header = -1;
					continue;
				}
				int cells = cellsOf(line);
				if (header < 0) {
					header = cells;
				} else if (cells != header) {
					problems.add(page + ":" + (n + 1) + ": " + cells + " cells, the header has " + header);
				}
			}
		}
		assertThat(problems).isEmpty();
	}

	/** The cells of a table's row: its pipes, less one, outside code spans and escaped. */
	private static int cellsOf(String row) {
		String outsideCode = row.replace("\\|", "").replaceAll("`[^`]*`", "x");
		return (int) outsideCode.chars().filter(c -> c == '|').count() - 1;
	}
}
