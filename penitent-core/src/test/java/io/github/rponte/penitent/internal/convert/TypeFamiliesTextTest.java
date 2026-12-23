package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The exact text of every refusal of the matrix of #507, pinned in a reference file before decision 0002 moves the
 * refusals into an {@code OracleType} per family (#564). {@link TypeFamiliesTest} asserts only whether each case is
 * taken or refused; this one, which refusal fires and its words, byte by byte, so that the move proves no message
 * changes. Besides the matrix's types, the types that no refusal checks today, which the move gathers apart, and the
 * refusal of a Java type the library does not carry.
 *
 * <p>A deliberate change regenerates the file, run with {@code -Dpenitent.refusals.update=true}: its diff shows every
 * case that changed.
 */
class TypeFamiliesTextTest {

	private static final String REFERENCE = "type-families-refusals.txt";

	/** The types no refusal of the matrix checks today: JSON, XMLTYPE and those Penitent does not know. */
	private static final List<OracleScalar> UNCHECKED = List.of(OracleScalar.of("JSON"), OracleScalar.of("XMLTYPE"),
			OracleScalar.of("SYS.XMLTYPE"), OracleScalar.of("VECTOR"), OracleScalar.of("SYS.ANYDATA"));

	/** Java types the library does not carry, which take a converter. */
	private static final List<Class<?>> NOT_CARRIED = List.of(LocalTime.class, OffsetTime.class, YearMonth.class,
			Map.class, List.class, StringBuilder.class, Object.class);

	@Test
	@DisplayName("every refusal of the families, sent, read and both ways, its own and the time zone's, as pinned")
	void as_pinned() throws IOException {
		List<String> lines = lines();
		if (Boolean.getBoolean("penitent.refusals.update")) {
			Path file = Path.of("src/test/resources", getClass().getPackageName().replace('.', '/'), REFERENCE);
			Files.createDirectories(file.getParent());
			Files.write(file, lines, StandardCharsets.UTF_8);
			return;
		}
		List<String> pinned;
		try (InputStream in = getClass().getResourceAsStream(REFERENCE)) {
			if (in == null) {
				fail(REFERENCE + " is missing: run with -Dpenitent.refusals.update=true to write it");
				return;
			}
			pinned = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		}
		List<String> changed = new ArrayList<>();
		for (int i = 0; i < Math.max(lines.size(), pinned.size()); i++) {
			String now = i < lines.size() ? lines.get(i) : "(none)";
			String then = i < pinned.size() ? pinned.get(i) : "(none)";
			if (!now.equals(then)) {
				changed.add("line " + (i + 1) + "\n  pinned: " + then + "\n  now:    " + now);
			}
		}
		assertThat(changed).as("refusals that changed; if meant, run with -Dpenitent.refusals.update=true")
				.isEmpty();
	}

	/** One line per case, {@code TYPE | Java | what | the refusal or taken}, a line break shown as {@code \n}. */
	private static List<String> lines() {
		List<OracleScalar> types = new ArrayList<>();
		TypeFamiliesTest.FAMILIES.forEach(family -> types.add(family.oracle()));
		types.addAll(UNCHECKED);
		List<String> lines = new ArrayList<>();
		for (OracleScalar type : types) {
			for (Class<?> java : TypeFamiliesTest.JAVA) {
				String name = type.shown() + " | " + java.getSimpleName();
				lines.add(name + " | sent | " + shown(OracleType.of(type).refusal(java, OracleType.Direction.SENT)));
				lines.add(name + " | read | " + shown(OracleType.of(type).refusal(java, OracleType.Direction.READ)));
				lines.add(name + " | both ways | " + shown(OracleType.of(type).refusal(java, OracleType.Direction.BOTH_WAYS)));
				lines.add(name + " | time zone | " + shown(OracleType.of(OracleScalar.of(type.type().toUpperCase(Locale.ROOT))).timeZoneRefusal(TypeFamiliesTest.boxed(java))));
			}
			for (Class<?> java : NOT_CARRIED) {
				lines.add(type.shown() + " | " + java.getSimpleName() + " | not carried | "
						+ shown(TextConversions.unknownRefusal(type, java, List.of())));
			}
		}
		return lines;
	}

	private static String shown(String refusal) {
		return refusal == null ? "taken" : refusal.replace("\n", "\\n");
	}
}
