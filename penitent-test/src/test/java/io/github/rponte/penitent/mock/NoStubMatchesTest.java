package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.eqIgnoringFields;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A call no stub matches fails with {@code ORA-20999}, built in the mocked body, as the call may come from PL/SQL
 * (#320). It shows the arguments as written, a composite as its JSON and SQL {@code NULL} as {@code null}, not as the
 * call is recorded for {@code verify}; and the stubs it was compared with, as the test wrote them, the last first, as
 * they are tried: a value in the same form as an argument, {@code any()}, {@code isNull()} and
 * {@code eqIgnoringFields} by name. Within the 2,048 bytes of a message: a long argument is cut with its length, and
 * the stubs that do not fit are counted.
 */
class NoStubMatchesTest {

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		BigDecimal takesItem(Item pItem);

		BigDecimal takesItemAndUf(Item pItem, String pUf);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_CALLS")
	interface Calls {
		BigDecimal itemFromPlsql(BigDecimal pId, String pUf);
	}

	@PlsqlPackage("FREIGHT_JSON_TEXT")
	interface NationalText {
		String quoteNational(String pOrder);
	}

	@PlsqlPackage("FREIGHT_DOCS")
	interface Docs {
		String quoteOf(String pOrder);
	}

	/** FREIGHT_ITEM_T. */
	record Item(Long id, String uf) {
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/** The reason of the ORA-20999 {@code call} fails with: the message, without the stack of the call. */
	private static String reason(Executable call) {
		PlsqlRoutineRaisedException raised = (PlsqlRoutineRaisedException) org.junit.jupiter.api.Assertions
				.assertThrows(PlsqlRoutineRaisedException.class, call);
		assertThat(raised.getCode()).isEqualTo(20999);
		return raised.getReason();
	}

	@Test
	@DisplayName("scalars: the arguments, and the stubs the last first, a matcher by its name")
	void scalars() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate("SP", "CE")).thenReturn(BigDecimal.ONE);
		when(mock.calculate(any(), eq("AM"))).thenReturn(BigDecimal.TEN);
		when(mock.calculate(isNull(), eq("RJ"))).thenReturn(BigDecimal.TEN);
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);

		assertThat(reason(() -> freights.calculate("SP", "XX"))).isEqualTo("PENITENT_IT_MOCKS.FREIGHTS.CALCULATE: no stub"
				+ " matches the arguments [\"SP\",\"XX\"]; the stubs, the last first: [isNull(),\"RJ\"], [any(),\"AM\"],"
				+ " [\"SP\",\"CE\"]");
		assertThat(reason(() -> freights.calculate(null, "XX"))).startsWith("PENITENT_IT_MOCKS.FREIGHTS.CALCULATE: no"
				+ " stub matches the arguments [null,\"XX\"]; ");
	}

	@Test
	@DisplayName("as the testing page shows it")
	void as_the_page_shows_it() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate("SP", "CE")).thenReturn(BigDecimal.ONE);
		when(mock.calculate(any(), eq("AM"))).thenReturn(BigDecimal.TEN);
		Freights freights = PlsqlPackages.create(Freights.class, dataSource);

		assertThat(reason(() -> freights.calculate("SP", "XX")).replace("PENITENT_IT_MOCKS", "SHOP"))
				.isEqualTo(VerifyFailureTest.page("testing.md#testing/no-stub-matches"));
	}

	@Test
	@DisplayName("an object type: as its JSON, not as recorded; NULL and NULL attributes apart; the stubs' values in"
			+ " the same form, eqIgnoringFields with the fields it ignores")
	void an_object_type() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItem(new Item(1L, "SP"))).thenReturn(BigDecimal.ONE);
		when(mock.takesItem(isNull())).thenReturn(BigDecimal.ONE);
		when(mock.takesItem(eqIgnoringFields(new Item(2L, null), "uf"))).thenReturn(BigDecimal.ONE);
		Args args = PlsqlPackages.create(Args.class, dataSource);
		String stubs = "; the stubs, the last first: [eqIgnoringFields({\"ID\":2}, \"uf\")], [isNull()],"
				+ " [{\"ID\":1,\"UF\":\"SP\"}]";

		assertThat(reason(() -> args.takesItem(new Item(1L, "CE")))).isEqualTo("PENITENT_IT_MOCKS.FREIGHT_COMPOSITE_ARGS"
				+ ".TAKES_ITEM: no stub matches the arguments [{\"ID\":1,\"UF\":\"CE\"}]" + stubs);
		assertThat(reason(() -> args.takesItem(new Item(null, null)))).isEqualTo("PENITENT_IT_MOCKS"
				+ ".FREIGHT_COMPOSITE_ARGS.TAKES_ITEM: no stub matches the arguments [{\"ID\":null,\"UF\":null}]" + stubs);
	}

	@Test
	@DisplayName("a call from PL/SQL shows the same")
	void from_plsql() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItem(new Item(1L, "SP"))).thenReturn(BigDecimal.ONE);
		Calls calls = PlsqlPackages.create(Calls.class, dataSource);

		assertThat(reason(() -> calls.itemFromPlsql(new BigDecimal("3"), "RJ"))).isEqualTo("PENITENT_IT_MOCKS"
				+ ".FREIGHT_COMPOSITE_ARGS.TAKES_ITEM: no stub matches the arguments [{\"ID\":3,\"UF\":\"RJ\"}]; the stubs,"
				+ " the last first: [{\"ID\":1,\"UF\":\"SP\"}]");
	}

	@Test
	@DisplayName("national text as text, not as the hexadecimal of its bytes that verify compares")
	void national_text() {
		NationalText mock = mocks.mock(NationalText.class);
		when(mock.quoteNational("ação")).thenReturn("ok");
		NationalText national = PlsqlPackages.create(NationalText.class, dataSource);

		assertThat(reason(() -> national.quoteNational("acao"))).isEqualTo("PENITENT_IT_MOCKS.FREIGHT_JSON_TEXT"
				+ ".QUOTE_NATIONAL: no stub matches the arguments [\"acao\"]; the stubs, the last first: [\"ação\"]");
	}

	@Test
	@DisplayName("a JSON argument as its document, SQL NULL and the JSON null both as null, from 21c on")
	void a_json_argument() throws Exception {
		try (var connection = TestDatabase.pool().getConnection()) {
			assumeTrue(connection.getMetaData().getDatabaseMajorVersion() >= 21, "the JSON type exists only from 21c on");
		}
		Docs mock = mocks.mock(Docs.class);
		when(mock.quoteOf("{\"a\":1}")).thenReturn("{}");
		Docs docs = PlsqlPackages.create(Docs.class, dataSource);
		String rest = "; the stubs, the last first: [{\"a\":1}]";

		assertThat(reason(() -> docs.quoteOf("{\"a\":2}"))).isEqualTo("PENITENT_IT_MOCKS.FREIGHT_DOCS.QUOTE_OF: no stub"
				+ " matches the arguments [{\"a\":2}]" + rest);
		assertThat(reason(() -> docs.quoteOf(null))).endsWith("the arguments [null]" + rest);
		assertThat(reason(() -> docs.quoteOf("null"))).endsWith("the arguments [null]" + rest);
	}

	@Test
	@DisplayName("a long argument is cut with its length, and the stubs still shown, within 2,048 bytes")
	void a_long_argument() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItemAndUf(any(), eq("SP"))).thenReturn(BigDecimal.ONE);
		Args args = PlsqlPackages.create(Args.class, dataSource);

		String reason = reason(() -> args.takesItemAndUf(new Item(1L, "CE"), "x".repeat(3_000)));
		assertThat(reason).startsWith("PENITENT_IT_MOCKS.FREIGHT_COMPOSITE_ARGS.TAKES_ITEM_AND_UF: no stub matches the"
				+ " arguments [{\"ID\":1,\"UF\":\"CE\"},\"xxx")
				.contains("... (3023 characters); the stubs, the last first: [any(),\"SP\"]");
		assertThat(reason.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(2_048);
	}

	@Test
	@DisplayName("a stub with a long value, a text above SQL's 4,000 bytes and within PL/SQL's 32,767, is cut, within"
			+ " 2,048 bytes")
	void a_long_stub() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItemAndUf(any(), eq("ç".repeat(16_000)))).thenReturn(BigDecimal.ONE);
		Args args = PlsqlPackages.create(Args.class, dataSource);

		String reason = reason(() -> args.takesItemAndUf(new Item(1L, "CE"), "XX"));
		assertThat(reason).contains("the arguments [{\"ID\":1,\"UF\":\"CE\"},\"XX\"]; the stubs, the last first:"
				+ " [any(),\"ççç").contains("... (16002 characters)]");
		assertThat(reason.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(2_048);
	}

	@Test
	@DisplayName("many stubs: those that fit, the last first, and how many more there are, within 2,048 bytes")
	void many_stubs() {
		Args mock = mocks.mock(Args.class);
		for (int i = 1; i <= 60; i++) {
			when(mock.takesItemAndUf(any(), eq("U" + i))).thenReturn(BigDecimal.ONE);
		}
		Args args = PlsqlPackages.create(Args.class, dataSource);

		String reason = reason(() -> args.takesItemAndUf(new Item(1L, "CE"), "XX"));
		assertThat(reason).contains("; the stubs, the last first: [any(),\"U60\"], [any(),\"U59\"], ")
				.containsPattern("\\[any\\(\\),\"U\\d+\"], \\.\\.\\. and \\d+ more$");
		assertThat(reason.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(2_048);
	}
}
