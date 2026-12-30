package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * The examples of docs/types.md, docs/errors.md and docs/converters.md for what 0.38.0 reads, sends or refuses anew
 * (#665): an {@code INDEX BY} with its keys, a collection of collections as an attribute, a collection of an evolved
 * type, a RECORD's {@code NOT NULL} field, a RECORD the database cannot describe, a {@code BFILE}, a
 * {@code SIMPLE_INTEGER}'s {@code NULL} and a converter of {@code Object}. The regions are what the pages show, and
 * {@link DocsPagesTest} checks that the pages still show them; each message is the one the library prints.
 */
class DocsReleaseTest extends OracleIntegrationTest {

	@PlsqlPackage("STOCK_PKG")
	interface Stock {

		// snippet: types/index-by-methods
		Map<Integer, BigDecimal> quantitiesById();                   // QUANTITY_BY_ID_T, INDEX BY PLS_INTEGER

		BigDecimal totalById(Map<Integer, BigDecimal> quantities);

		Map<String, BigDecimal> quantitiesByUf();                    // QUANTITY_BY_UF_T, INDEX BY VARCHAR2(2)

		BigDecimal totalByUf(Map<String, BigDecimal> quantities);
		// end-snippet

		// snippet: types/collection-of-collections-attribute
		@PlsqlType("SHELF_T")
		record Shelf(String label, List<List<String>> shelfRows) {   // SHELF_ROWS_T, a TABLE OF SHELF_ROW_T
		}

		Shelf echoShelf(Shelf shelf);
		// end-snippet

		BigDecimal reserve(Integer quantity);
	}

	@PlsqlPackage("PARCELS_PKG")
	interface Parcels {
		record Parcel(String code, BigDecimal weight) {
		}

		BigDecimal weigh(Parcel parcel);

		record Box(String code, Integer items) {
		}

		Box boxOf(String code);

		@PlsqlRoutine("COUNTED_BOX_OF")
		Box countedBoxOf(String code);

		BigDecimal photoSize(byte[] photo);
	}

	@PlsqlPackage("NOTICES_PKG")
	interface Notices {
		record Recipient(String name, String address) {
		}

		record Notice(String subject, Map<Integer, Recipient> recipients) {
		}

		String sent(Notice notice);
	}

	@PlsqlPackage("NOTICES_PKG")
	interface Subjects {

		// snippet: types/evolved-collection-ignored
		@PlsqlIgnoreAttributes(value = "RECIPIENTS", writesNull = true)
		record Subject(String subject) {
		}

		String sent(Subject notice);
		// end-snippet
	}

	private final Stock stock = PlsqlPackages.create(Stock.class, DATA_SOURCE);

	private static final BigDecimal ONE = BigDecimal.ONE;
	private static final BigDecimal TEN = BigDecimal.TEN;

	@Test
	@DisplayName("an INDEX BY read and sent with its keys, as a Map; a null key refused, naming the parameter")
	void index_by_with_its_keys() {
		// snippet: types/index-by-calls
		Map<Integer, BigDecimal> byId = stock.quantitiesById();       // {7=3, 42=10}, in the order of its keys
		BigDecimal total = stock.totalById(Map.of(7, ONE, -3, TEN));  // sparse and negative keys, sent as they are
		Map<String, BigDecimal> byUf = stock.quantitiesByUf();       // {AC=3, SP=9}, in Oracle's order of its keys
		// end-snippet

		assertThat(byId).containsExactly(Map.entry(7, BigDecimal.valueOf(3)), Map.entry(42, BigDecimal.TEN));
		assertThat(total).isEqualByComparingTo("11");
		assertThat(byUf).containsExactly(Map.entry("AC", BigDecimal.valueOf(3)), Map.entry("SP", BigDecimal.valueOf(9)));

		Map<String, BigDecimal> nullKey = new HashMap<>();
		nullKey.put(null, ONE);
		assertThatThrownBy(() -> stock.totalByUf(nullKey)).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"types.md#index-by-null-key"));
	}

	@Test
	@DisplayName("a collection of collections as an OBJECT's attribute, read and sent as a List of Lists")
	void collection_of_collections_attribute() {
		Stock.Shelf shelf = new Stock.Shelf("A", List.of(List.of("a", "b"), List.of()));

		assertThat(stock.echoShelf(shelf)).isEqualTo(shelf);
	}

	@Test
	@DisplayName("a package collection of an evolved type refused, naming the field; ignored, the call goes")
	void evolved_collection() {
		assumePackageTypesBound();
		Notices notices = PlsqlPackages.create(Notices.class, DATA_SOURCE);
		assertThatThrownBy(() -> notices.sent(new Notices.Notice("Shipped", Map.of())))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"types.md#evolved-collection"));

		Subjects subjects = PlsqlPackages.create(Subjects.class, DATA_SOURCE);
		assertThat(subjects.sent(new Subjects.Subject("Shipped"))).isEqualTo("Shipped");
	}

	@Test
	@DisplayName("a null into a RECORD's NOT NULL field refused, naming the field; the switch that sends it")
	void not_null_field() {
		Parcels parcels = PlsqlPackages.create(Parcels.class, DATA_SOURCE);
		assertThatThrownBy(() -> parcels.weigh(new Parcels.Parcel("P1", null))).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"types.md#not-null-field"));
		assertThat(parcels.weigh(new Parcels.Parcel("P1", BigDecimal.ZERO))).isEqualByComparingTo("0");

		DataSource dataSource = DATA_SOURCE;
		// snippet: types/not-null-switch
		Parcels atRisk = PlsqlPackages.create(Parcels.class, dataSource,
		        PlsqlSettings.defaults().withFeature(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS, false));
		// end-snippet
		assertThat(atRisk.weigh(new Parcels.Parcel("P1", BigDecimal.ONE))).isEqualByComparingTo("1");
	}

	@Test
	@DisplayName("a RECORD with a field of an integer subtype with a RANGE refused; one of PLS_INTEGER read")
	void record_with_a_range_field() {
		assumePackageTypesBound();
		Parcels parcels = PlsqlPackages.create(Parcels.class, DATA_SOURCE);
		assertThatThrownBy(() -> parcels.boxOf("B1")).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"types.md#record-range-field"));
		assertThat(parcels.countedBoxOf("B1")).isEqualTo(new Parcels.Box("B1", 2));
	}

	@Test
	@DisplayName("a BFILE parameter refused before the call, pointing to a block")
	void bfile_refused() {
		Parcels parcels = PlsqlPackages.create(Parcels.class, DATA_SOURCE);
		assertThatThrownBy(() -> parcels.photoSize(new byte[] { 1 })).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"types.md#bfile-refused"));
	}

	@Test
	@DisplayName("a NULL into a SIMPLE_INTEGER's ORA-06502, explained as the call's, not the routine's")
	void null_into_a_not_null_subtype() {
		assertThatThrownBy(() -> stock.reserve(null)).isInstanceOf(PlsqlRoutineRaisedException.class)
				.satisfies(e -> {
					// the driver's URL line is driver 21's and later's: the page shows the explanation
					String message = Docs.asDocumented(e.getMessage(), getClass());
					String explained = message.substring(message.indexOf("ORA-06502 came from the call"));
					Docs.assertPagesShow(explained, "errors.md#ora-06502-at-the-call");
				});
	}

	public static final class TextOfUuid implements PlsqlConverter<UUID, Object> {
		@Override
		public Object toDatabase(UUID value) {
			return value.toString();
		}

		@Override
		public UUID fromDatabase(Object value) {
			return UUID.fromString(value.toString());
		}
	}

	@Test
	@DisplayName("a converter whose database side is Object refused when registered")
	void converter_of_object() {
		assertThatThrownBy(() -> PlsqlConverters.of(new TextOfUuid())).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(e.getMessage(), "converters.md#converter-of-object"));
	}
}
