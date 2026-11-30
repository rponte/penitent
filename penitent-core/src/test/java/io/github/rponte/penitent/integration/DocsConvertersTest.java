package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.convert.PlsqlEnumCodeConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.integration.DocsConvertersTest.Converters.TaxIdConverter;
import io.github.rponte.penitent.integration.DocsConvertersTest.DatesAsText.DayMonthYear;

/**
 * The examples of docs/converters.md, in the page's order. The regions are what the page shows, and
 * {@link DocsPagesTest} checks that the page still shows them. A class nested in an interface is static, as the
 * annotation needs, like the page's top-level one.
 */
class DocsConvertersTest extends OracleIntegrationTest {

	// snippet: converters/value-object
	public record TaxId(String value) {
	}

	@PlsqlPackage("CUSTOMERS_PKG")
	public interface Customers {

	    Long findByTaxId(TaxId taxId);
	}
	// end-snippet

	interface Converters {

		// snippet: converters/converter
		public class TaxIdConverter implements PlsqlConverter<TaxId, String> {

		    // Java -> database: what goes to the routine
		    @Override
		    public String toDatabase(TaxId taxId) {
		        return taxId == null ? null : taxId.value();
		    }

		    // database -> Java: what comes back from it
		    @Override
		    public TaxId fromDatabase(String value) {
		        return value == null ? null : new TaxId(value);
		    }
		}
		// end-snippet
	}

	interface OneMethod {

		// snippet: converters/annotation
		@PlsqlPackage("CUSTOMERS_PKG")
		public interface Customers {

		    Long findByTaxId(@PlsqlConvert(TaxIdConverter.class) TaxId taxId);
		}
		// end-snippet
	}

	// snippet: converters/tier
	public enum Tier {
	    GOLD("G"), SILVER("S");

	    private final String code;

	    Tier(String code) {
	        this.code = code;
	    }

	    public String code() {
	        return code;
	    }
	}
	// end-snippet

	@PlsqlPackage("CUSTOMERS_PKG")
	interface CustomerRecords {

		// snippet: converters/rowtype
		public record Customer(Long id, String name, TaxId taxId, Tier tier,
		                       @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean vip,
		                       LocalDate bornOn, LocalDateTime createdAt) {
		}

		Customer findCustomer(long id);   // customers.findCustomer(1).taxId() is TaxId[value=12345678901]
		// end-snippet

		// snippet: converters/tier-methods
		Tier tierOf(long id);         // customers.tierOf(1) is GOLD
		int countByTier(Tier tier);   // customers.countByTier(Tier.SILVER) sends 'S'
		// end-snippet
	}

	interface TierConverters {

		// snippet: converters/tier-converter
		public class TierConverter extends PlsqlEnumCodeConverter<Tier, String> {
		    public TierConverter() {
		        super(Tier.class, String.class, Tier::code);
		    }
		}
		// end-snippet
	}

	@PlsqlPackage("CUSTOMERS_PKG")
	interface TierByAnnotation {
		@PlsqlConvert(TierConverters.TierConverter.class)
		Tier tierOf(long id);
	}

	interface DatesAsText {

		// snippet: converters/date-as-text
		public class DayMonthYear implements PlsqlConverter<LocalDate, String> {

		    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd/MM/uuuu");

		    @Override
		    public String toDatabase(LocalDate day) {
		        return day == null ? null : day.format(FORMAT);
		    }

		    @Override
		    public LocalDate fromDatabase(String text) {
		        return text == null ? null : LocalDate.parse(text, FORMAT);
		    }
		}

		@PlsqlPackage("CUSTOMER_DATES_PKG")
		public interface CustomerDates {

		    @PlsqlConvert(DayMonthYear.class)
		    LocalDate lastOrderOn(long id);

		    int customersSince(@PlsqlConvert(DayMonthYear.class) LocalDate day);
		}
		// end-snippet
	}

	interface TimesOfDay {

		// snippet: converters/time-of-day
		public class TimeSinceMidnight implements PlsqlConverter<LocalTime, Duration> {

		    @Override
		    public Duration toDatabase(LocalTime time) {
		        return time == null ? null : Duration.ofNanos(time.toNanoOfDay());
		    }

		    @Override
		    public LocalTime fromDatabase(Duration interval) {
		        return interval == null ? null : LocalTime.ofNanoOfDay(interval.toNanos());
		    }
		}

		public class HourMinute implements PlsqlConverter<LocalTime, String> {

		    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm");

		    @Override
		    public String toDatabase(LocalTime time) {
		        return time == null ? null : time.format(FORMAT);
		    }

		    @Override
		    public LocalTime fromDatabase(String text) {
		        return text == null ? null : LocalTime.parse(text, FORMAT);
		    }
		}

		@PlsqlPackage("CUSTOMER_DATES_PKG")
		public interface OpeningHours {

		    @PlsqlConvert(TimeSinceMidnight.class)
		    LocalTime opensAt(long id);    // 09:00, from the INTERVAL +00 09:00:00

		    @PlsqlConvert(HourMinute.class)
		    LocalTime closesAt(long id);   // 18:30, from '18:30'
		}
		// end-snippet
	}

	@PlsqlPackage("CUSTOMER_DATES_PKG")
	interface TimeWithoutConverter {
		LocalTime opensAt(long id);
	}

	@PlsqlPackage("CUSTOMER_DATES_PKG")
	interface DateOnText {
		LocalDate lastOrderOn(long id);
	}

	/** D = LocalDate: a date both ways, which the table refuses on a VARCHAR2. */
	public static class SameDay implements PlsqlConverter<LocalDate, LocalDate> {

		@Override
		public LocalDate toDatabase(LocalDate day) {
			return day;
		}

		@Override
		public LocalDate fromDatabase(LocalDate day) {
			return day;
		}
	}

	/** D = String with the ISO 8601 text, as it is read from a DATE. */
	public static class IsoText implements PlsqlConverter<String, String> {

		@Override
		public String toDatabase(String text) {
			return text;
		}

		@Override
		public String fromDatabase(String text) {
			return text;
		}
	}

	/** J = Instant, D = LocalDateTime, in UTC: a TIMESTAMP's time zone dropped on purpose. */
	public static class UtcInstant implements PlsqlConverter<java.time.Instant, LocalDateTime> {

		@Override
		public LocalDateTime toDatabase(java.time.Instant instant) {
			return instant == null ? null : LocalDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
		}

		@Override
		public java.time.Instant fromDatabase(LocalDateTime local) {
			return local == null ? null : local.toInstant(java.time.ZoneOffset.UTC);
		}
	}

	/** J = OffsetDateTime, D = OffsetDateTime: a time zone a TIMESTAMP does not keep. */
	public static class SameOffset implements PlsqlConverter<java.time.OffsetDateTime, java.time.OffsetDateTime> {

		@Override
		public java.time.OffsetDateTime toDatabase(java.time.OffsetDateTime value) {
			return value;
		}

		@Override
		public java.time.OffsetDateTime fromDatabase(java.time.OffsetDateTime value) {
			return value;
		}
	}

	@PlsqlPackage("CUSTOMER_DATES_PKG")
	interface TablePairs {
		@PlsqlConvert(SameDay.class)
		@io.github.rponte.penitent.PlsqlRoutine("LAST_ORDER_ON")
		LocalDate dateOnTextRead(long id);

		@io.github.rponte.penitent.PlsqlRoutine("CUSTOMERS_SINCE")
		int dateOnTextSent(@PlsqlConvert(SameDay.class) LocalDate day);

		@io.github.rponte.penitent.PlsqlRoutine("CUSTOMERS_BORN_SINCE")
		int textOnDateSent(@PlsqlConvert(IsoText.class) String day);

		@io.github.rponte.penitent.PlsqlRoutine("CUSTOMERS_CREATED_SINCE")
		int instantOnTimestampSent(@PlsqlConvert(UtcInstant.class) java.time.Instant at);

		@io.github.rponte.penitent.PlsqlRoutine("CUSTOMERS_CREATED_SINCE")
		int offsetOnTimestampSent(@PlsqlConvert(SameOffset.class) java.time.OffsetDateTime at);
	}

	@PlsqlPackage("CUSTOMERS_PKG")
	interface TablePairsOnCustomers {
		@PlsqlConvert(IsoText.class)
		@io.github.rponte.penitent.PlsqlRoutine("BORN_ON")
		String textOnDateRead(long id);

		@PlsqlConvert(UtcInstant.class)
		@io.github.rponte.penitent.PlsqlRoutine("CREATED_AT")
		java.time.Instant instantOnTimestamp(long id);

		@PlsqlConvert(SameOffset.class)
		@io.github.rponte.penitent.PlsqlRoutine("CREATED_AT")
		java.time.OffsetDateTime offsetOnTimestamp(long id);
	}

	private final DataSource dataSource = DATA_SOURCE;

	@Test
	@DisplayName("a type Penitent does not know is refused before the call, saying to declare a converter")
	void unknown_type() {
		Customers customers = PlsqlPackages.create(Customers.class, dataSource);

		assertThatThrownBy(() -> customers.findByTaxId(new TaxId("12345678901")))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"converters.md#converter-unknown-type"));
	}

	@Test
	@DisplayName("a converter on one method, with @PlsqlConvert")
	void on_one_method() {
		// snippet: converters/annotation-call
		OneMethod.Customers customers = PlsqlPackages.create(OneMethod.Customers.class, dataSource);

		customers.findByTaxId(new TaxId("12345678901"));   // 1
		// end-snippet

		assertThat(customers.findByTaxId(new TaxId("12345678901"))).isEqualTo(1L);
	}

	@Test
	@DisplayName("a converter for every method of an interface, in a registry, attributes included")
	void in_a_registry() {
		// snippet: converters/registry
		PlsqlConverters converters = PlsqlConverters.of(new TaxIdConverter());

		Customers customers = PlsqlPackages.create(Customers.class, dataSource, converters);

		customers.findByTaxId(new TaxId("12345678901"));   // 1
		// end-snippet

		assertThat(customers.findByTaxId(new TaxId("12345678901"))).isEqualTo(1L);
		CustomerRecords records = PlsqlPackages.create(CustomerRecords.class, dataSource, PlsqlConverters.of(
				new TaxIdConverter(), PlsqlConverter.enumByCode(Tier.class, String.class, Tier::code)));
		assertThat(records.findCustomer(1).taxId()).hasToString("TaxId[value=12345678901]");
	}

	@Test
	@DisplayName("the same converter, without a class of its own")
	void without_a_class() {
		// snippet: converters/of
		PlsqlConverter<TaxId, String> taxIds = PlsqlConverter.of(
		        TaxId.class,                                     // J: the type your code declares
		        String.class,                                    // D: the type Penitent carries to the VARCHAR2
		        taxId -> taxId == null ? null : taxId.value(),   // toDatabase: J -> D
		        text -> text == null ? null : new TaxId(text));  // fromDatabase: D -> J
		// end-snippet

		assertThat(PlsqlPackages.create(Customers.class, dataSource, PlsqlConverters.of(taxIds))
				.findByTaxId(new TaxId("12345678901"))).isEqualTo(1L);

		// snippet: converters/lambdas
		PlsqlConverters converters = PlsqlConverters.of(
		        PlsqlConverter.ofNullable(TaxId.class, String.class, TaxId::value, TaxId::new));
		// end-snippet

		Customers customers = PlsqlPackages.create(Customers.class, dataSource, converters);
		assertThat(customers.findByTaxId(new TaxId("12345678901"))).isEqualTo(1L);
	}

	@Test
	@DisplayName("several converters in a registry; one per type, the duplicate's message; with() replaces one")
	void several_converters() {
		// snippet: converters/several
		PlsqlConverters converters = PlsqlConverters.of(
		        new TaxIdConverter(),
		        PlsqlConverter.enumByCode(Tier.class, String.class, Tier::code));
		// end-snippet

		CustomerRecords records = PlsqlPackages.create(CustomerRecords.class, dataSource, converters);
		assertThat(records.findCustomer(1).taxId()).hasToString("TaxId[value=12345678901]");
		assertThat(records.findCustomer(1).tier()).isEqualTo(Tier.GOLD);

		assertThatThrownBy(() -> PlsqlConverters.of(new TaxIdConverter(),
				PlsqlConverter.ofNullable(TaxId.class, String.class, TaxId::value, TaxId::new)))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"converters.md#converter-duplicate"));

		// snippet: converters/with
		PlsqlConverters mine = converters.with(PlsqlConverters.of(
		        PlsqlConverter.ofNullable(TaxId.class, String.class, taxId -> taxId.value().strip(), TaxId::new)));
		// end-snippet

		assertThat(PlsqlPackages.create(Customers.class, dataSource, mine).findByTaxId(new TaxId(" 12345678901 ")))
				.isEqualTo(1L);
	}

	@Test
	@DisplayName("an enum by code, in parameters, results and attributes")
	void enum_by_code() {
		// snippet: converters/registry-with-tier
		PlsqlConverters converters = PlsqlConverters.of(
		        PlsqlConverter.enumByCode(Tier.class, String.class, Tier::code));
		// end-snippet

		CustomerRecords customers = PlsqlPackages.create(CustomerRecords.class, dataSource,
				converters.with(PlsqlConverters.of(new TaxIdConverter())));

		assertThat(customers.tierOf(1)).isEqualTo(Tier.GOLD);
		assertThat(customers.countByTier(Tier.SILVER)).isEqualTo(1);
		assertThat(customers.findCustomer(1).taxId()).hasToString("TaxId[value=12345678901]");
		assertThat(customers.findCustomer(1).tier()).isEqualTo(Tier.GOLD);
		assertThat(customers.findCustomer(2).taxId()).isNull();

		TierByAnnotation tiers = PlsqlPackages.create(TierByAnnotation.class, dataSource);
		assertThat(tiers.tierOf(1)).isEqualTo(Tier.GOLD);
	}

	@Test
	@DisplayName("the message of a converter that does not expect NULL")
	void converter_null() {
		Customers strict = PlsqlPackages.create(Customers.class, dataSource, PlsqlConverters.of(
				PlsqlConverter.of(TaxId.class, String.class, TaxId::value, TaxId::new)));

		assertThatThrownBy(() -> strict.findByTaxId(null))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"converters.md#converter-null"));
	}

	@Test
	@DisplayName("a date the routine keeps as text, with its format stated in the converter")
	void date_as_text() {
		// snippet: converters/date-as-text-call
		DatesAsText.CustomerDates dates = PlsqlPackages.create(DatesAsText.CustomerDates.class, dataSource);

		dates.lastOrderOn(1);                            // 2026-11-28, from '28/11/2026'
		dates.customersSince(LocalDate.of(1990, 1, 1));  // 1, sending '01/01/1990'
		// end-snippet

		assertThat(dates.lastOrderOn(1)).isEqualTo(LocalDate.of(2026, 11, 28));
		assertThat(dates.customersSince(LocalDate.of(1990, 1, 1))).isEqualTo(1);
	}

	@Test
	@DisplayName("a date read from a text without a converter is refused, its format stated nowhere")
	void date_on_text_refused() {
		DateOnText dates = PlsqlPackages.create(DateOnText.class, dataSource);

		assertThatThrownBy(() -> dates.lastOrderOn(1))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"converters.md#converter-date-on-text", "troubleshooting.md#date-on-text"));
	}

	@Test
	@DisplayName("each row of the page's table of D against the routine's type, as it says")
	void the_table_of_pairs() {
		TablePairs pairs = PlsqlPackages.create(TablePairs.class, dataSource);
		TablePairsOnCustomers customers = PlsqlPackages.create(TablePairsOnCustomers.class, dataSource);

		// VARCHAR2 and D = LocalDate: refused, both ways
		assertThatThrownBy(() -> pairs.dateOnTextRead(1)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a VARCHAR2, and a LocalDate would be read from its text");
		assertThatThrownBy(() -> pairs.dateOnTextSent(LocalDate.of(1990, 1, 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a VARCHAR2, and a LocalDate would be written");
		// DATE and D = String: refused when sent; read, the ISO 8601 text
		assertThatThrownBy(() -> pairs.textOnDateSent("01/01/1990")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a DATE, and a String would be read in the session's date format");
		assertThat(customers.textOnDateRead(1)).isEqualTo("1990-04-12T00:00:00");
		// TIMESTAMP: D = LocalDateTime from an Instant accepted, D = OffsetDateTime refused
		assertThat(customers.instantOnTimestamp(1)).isNotNull();
		assertThatThrownBy(() -> customers.offsetOnTimestamp(1)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("OffsetDateTime would lose the time zone");
		assertThat(pairs.instantOnTimestampSent(java.time.Instant.parse("2000-01-01T00:00:00Z"))).isPositive();
		assertThatThrownBy(() -> pairs.offsetOnTimestampSent(java.time.OffsetDateTime.now()))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("OffsetDateTime would lose the time zone");
	}

	@Test
	@DisplayName("a time of day, with the converter of the form the routine keeps it in; refused without one")
	void a_time_of_day() {
		TimesOfDay.OpeningHours hours = PlsqlPackages.create(TimesOfDay.OpeningHours.class, dataSource);

		assertThat(hours.opensAt(1)).isEqualTo(LocalTime.of(9, 0));
		assertThat(hours.closesAt(1)).isEqualTo(LocalTime.of(18, 30));
		assertThatThrownBy(() -> PlsqlPackages.create(TimeWithoutConverter.class, dataSource).opensAt(1))
				.isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> Docs.assertPagesShow(Docs.asDocumented(e.getMessage(), getClass()),
						"converters.md#converter-time-of-day"));
	}
}
