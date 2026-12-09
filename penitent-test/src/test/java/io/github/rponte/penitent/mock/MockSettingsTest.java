package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.doReturn;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.mock.scanned.ScannedCodes;
import io.github.rponte.penitent.mock.spring.EnablePlsqlMocks;
import io.github.rponte.penitent.spring.EnablePlsqlPackages;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * A mock describes a routine, matches a stub's arguments and writes its values as the application's proxy does (#395):
 * with the bind and the converters of the {@link PlsqlSettings} that proxy was created with, not only with those its
 * interface declares. {@code mock(instance)} takes that proxy's; {@code mock(Class, settings)} the ones given; and
 * {@code mock(Class)}, with {@code @EnablePlsqlMocks}, those of the context's bean of the interface, or of its
 * {@code PlsqlSettings} bean.
 */
public class MockSettingsTest {

	/** {@code FREIGHTS.CALCULATE(P_ORIGIN, P_DESTINATION)}, its parameters in the other order, for a bind by name. */
	@PlsqlPackage("FREIGHTS")
	public interface ByName {
		BigDecimal calculate(String pDestination, String pOrigin);
	}

	/** The parameters in the routine's order, bound by position whatever the settings say: the interface wins. */
	@PlsqlPackage(value = "FREIGHTS", bind = PlsqlBind.BY_POSITION)
	public interface ByPositionDeclared {
		BigDecimal calculate(String pOrigin, String pDestination);
	}

	public record Origin(String uf) {
	}

	public record Code(String value) {
	}

	public static class OriginConverter implements PlsqlConverter<Origin, String> {
		@Override
		public String toDatabase(Origin value) {
			return value == null ? null : value.uf();
		}

		@Override
		public Origin fromDatabase(String value) {
			return value == null ? null : new Origin(value);
		}
	}

	/** A code is kept with the prefix {@code C-} in the database. */
	public static class CodeConverter implements PlsqlConverter<Code, String> {
		@Override
		public String toDatabase(Code value) {
			return value == null ? null : "C-" + value.value();
		}

		@Override
		public Code fromDatabase(String value) {
			return value == null ? null : new Code(value.substring(2));
		}
	}

	/** Another prefix, of another length, so that a value written by one and read by the other comes out wrong. */
	public static class LongPrefixConverter implements PlsqlConverter<Code, String> {
		@Override
		public String toDatabase(Code value) {
			return value == null ? null : "XYZ-" + value.value();
		}

		@Override
		public Code fromDatabase(String value) {
			return value == null ? null : new Code(value.substring(4));
		}
	}

	/** Neither interface declares a converter: they come from the settings. */
	@PlsqlPackage("FREIGHTS")
	public interface Converted {
		BigDecimal calculate(Origin pOrigin, String pDestination);
	}

	@PlsqlPackage("FREIGHT_TYPES")
	public interface Codes {
		Code codeOf(BigDecimal pId);

		void load(BigDecimal pId, PlsqlOut<String> pUf, PlsqlOut<String> pActive, PlsqlOut<java.util.Date> pCreated,
				PlsqlOut<Code> pCode);
	}

	/** The control: the same bind and converter, declared by the interface instead of the settings. */
	@PlsqlPackage(value = "FREIGHTS", bind = PlsqlBind.BY_NAME)
	public interface ByNameDeclared {
		BigDecimal calculate(String pDestination, String pOrigin);
	}

	@PlsqlPackage("FREIGHT_TYPES")
	public interface CodesDeclared {
		@PlsqlConvert(CodeConverter.class)
		Code codeOf(BigDecimal pId);
	}

	static final PlsqlSettings BY_NAME = PlsqlSettings.defaults().withBind(PlsqlBind.BY_NAME);

	static final PlsqlSettings CONVERTERS = PlsqlSettings.defaults()
			.withConverters(PlsqlConverters.of(new OriginConverter(), new CodeConverter()));

	static final PlsqlSettings LONG_PREFIX = PlsqlSettings.defaults()
			.withConverters(PlsqlConverters.of(new LongPrefixConverter()));

	static DataSource pool;

	static DataSource dataSource;

	@BeforeAll
	static void startDatabase() {
		pool = TestDatabase.pool();
		dataSource = PlsqlMocks.wrap(pool);
	}

	/** What {@code FREIGHT_TYPES.CODE_OF(1)} answers PL/SQL or SQL, as the stub wrote it. */
	static String codeOfOneInSql() {
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT FREIGHT_TYPES.CODE_OF(1) FROM DUAL")) {
			result.next();
			return result.getString(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	abstract static class WithMocks {

		PlsqlMocks mocks;

		@BeforeEach
		void begin() {
			mocks = PlsqlMocks.on(dataSource);
			mocks.begin();
		}

		@AfterEach
		void end() {
			mocks.end();
		}
	}

	@Nested
	@DisplayName("mock(instance): the settings of the application's proxy")
	class FromTheInstance extends WithMocks {

		@Test
		@DisplayName("control: the same bind and converter declared by the interface, which the mock reads too")
		void declared_by_the_interface() {
			// arrange
			ByNameDeclared freights = PlsqlPackages.create(ByNameDeclared.class, dataSource);
			CodesDeclared codes = PlsqlPackages.create(CodesDeclared.class, dataSource);

			// act
			when(mocks.mock(freights).calculate("CE", "SP")).thenReturn(new BigDecimal("24.90"));
			when(mocks.mock(codes).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			// assert
			assertThat(freights.calculate("CE", "SP")).isEqualByComparingTo("24.90");
			assertThat(codes.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
		}

		@Test
		@DisplayName("the settings bind by name: a stub and verify match each argument to its parameter by name")
		void bind_by_name() {
			// arrange
			ByName freights = PlsqlPackages.create(ByName.class, dataSource, BY_NAME);
			ByName mock = mocks.mock(freights);

			// act
			when(mock.calculate("CE", "SP")).thenReturn(new BigDecimal("24.90"));

			// assert
			assertThat(freights.calculate("CE", "SP")).isEqualByComparingTo("24.90");
			verify(mock).calculate("CE", "SP");
			verify(mock, PlsqlMocks.never()).calculate("SP", "CE");
		}

		@Test
		@DisplayName("the settings bind by name: of two stubs whose arguments swap, each answers its own call")
		void bind_by_name_two_stubs() {
			// arrange
			ByName freights = PlsqlPackages.create(ByName.class, dataSource, BY_NAME);
			ByName mock = mocks.mock(freights);

			// act
			when(mock.calculate("CE", "SP")).thenReturn(new BigDecimal("10"));
			when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("20"));

			// assert
			assertThat(freights.calculate("CE", "SP")).as("to CE, from SP").isEqualByComparingTo("10");
			assertThat(freights.calculate("SP", "CE")).as("to SP, from CE").isEqualByComparingTo("20");
		}

		@Test
		@DisplayName("the interface's bind wins over the settings', for the mock as for the call")
		void bind_declared_wins() {
			// arrange
			ByPositionDeclared freights = PlsqlPackages.create(ByPositionDeclared.class, dataSource, BY_NAME);

			// act
			when(mocks.mock(freights).calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

			// assert
			assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("24.90");
		}

		@Test
		@DisplayName("the settings' converter of a parameter: a stub matches the argument as the call binds it")
		void converter_of_a_parameter() {
			// arrange
			Converted freights = PlsqlPackages.create(Converted.class, dataSource, CONVERTERS);
			Converted mock = mocks.mock(freights);

			// act
			when(mock.calculate(new Origin("SP"), "CE")).thenReturn(new BigDecimal("24.90"));

			// assert
			assertThat(freights.calculate(new Origin("SP"), "CE")).isEqualByComparingTo("24.90");
			verify(mock).calculate(new Origin("SP"), "CE");
		}

		@Test
		@DisplayName("the settings' converter of the return value: a stub returns it as the call reads it back, and as"
				+ " PL/SQL sees it")
		void converter_of_the_return_value() {
			// arrange
			Codes codes = PlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
			Codes mock = mocks.mock(codes);

			// act
			when(mock.codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			// assert
			assertThat(codes.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
			assertThat(codeOfOneInSql()).isEqualTo("C-A1");
		}

		@Test
		@DisplayName("the settings' converter of an OUT parameter: a stub sets it as the call reads it back")
		void converter_of_an_out_parameter() {
			// arrange
			Codes codes = PlsqlPackages.create(Codes.class, dataSource, CONVERTERS);

			// act
			doNothing().when(mocks.mock(codes)).load(eq(BigDecimal.ONE), out("SP"), out("Y"), out(null),
					out(new Code("7")));

			// assert
			PlsqlOut<Code> code = new PlsqlOut<>();
			codes.load(BigDecimal.ONE, new PlsqlOut<>(), new PlsqlOut<>(), new PlsqlOut<>(), code);
			assertThat(code.get()).isEqualTo(new Code("7"));
		}

		@Test
		@DisplayName("doReturn() writes the value with the settings' converter too")
		void do_return() {
			// arrange
			Codes codes = PlsqlPackages.create(Codes.class, dataSource, CONVERTERS);

			// act
			doReturn(new Code("B2")).when(mocks.mock(codes)).codeOf(BigDecimal.ONE);

			// assert
			assertThat(codes.codeOf(BigDecimal.ONE)).isEqualTo(new Code("B2"));
		}

		@Test
		@DisplayName("the interface's converter wins over the settings' for the same type, for the mock as for the call")
		void converter_declared_wins() {
			// arrange
			CodesDeclared codes = PlsqlPackages.create(CodesDeclared.class, dataSource, LONG_PREFIX);

			// act
			when(mocks.mock(codes).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			// assert
			assertThat(codes.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
			assertThat(codeOfOneInSql()).isEqualTo("C-A1");
		}

		@Test
		@DisplayName("a view of the proxy, bound to a connection, has its settings")
		void a_view() throws SQLException {
			// arrange
			Codes codes = PlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
			try (Connection connection = dataSource.getConnection()) {
				Codes view = PlsqlPackages.using(codes, connection);

				// act
				when(mocks.mock(view).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

				// assert
				assertThat(view.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
			}
		}

		@Test
		@DisplayName("a proxy a framework wrapped, as Spring does for @Validated, has its settings")
		void a_wrapped_proxy() {
			// arrange
			Codes codes = PlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
			ProxyFactory factory = new ProxyFactory(codes);
			factory.addInterface(Codes.class);
			factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());
			Codes wrapped = (Codes) factory.getProxy();

			// act
			when(mocks.mock(wrapped).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			// assert
			assertThat(wrapped.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
		}
	}

	@Nested
	@DisplayName("mock(Class, settings): the settings given, for a proxy the test cannot reach")
	class WithSettings extends WithMocks {

		/** As code under test that creates its own proxy, which the test does not see. */
		private BigDecimal freightFromCode(String destination, String origin) {
			return PlsqlPackages.create(ByName.class, dataSource, BY_NAME).calculate(destination, origin);
		}

		@Test
		@DisplayName("the bind by name of the code under test")
		void bind_by_name() {
			// arrange
			ByName mock = mocks.mock(ByName.class, BY_NAME);

			// act
			when(mock.calculate("CE", "SP")).thenReturn(new BigDecimal("10"));
			when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("20"));

			// assert
			assertThat(freightFromCode("CE", "SP")).isEqualByComparingTo("10");
			verify(mock).calculate("CE", "SP");
		}

		@Test
		@DisplayName("the converter of the code under test, through the class of a proxy too")
		void converter() {
			// arrange
			Codes codes = PlsqlPackages.create(Codes.class, dataSource, CONVERTERS);

			// act
			when(mocks.mock(Codes.class, CONVERTERS).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));
			when(mocks.mock(codes.getClass(), CONVERTERS).codeOf(BigDecimal.TEN)).thenReturn(new Code("B2"));

			// assert
			assertThat(codes.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
			assertThat(codes.codeOf(BigDecimal.TEN)).isEqualTo(new Code("B2"));
		}

		@Test
		@DisplayName("two mocks of one interface with different converters: each writes its stub as its own proxy reads"
				+ " it")
		void one_interface_two_converters() {
			// arrange
			Codes shortPrefix = PlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
			Codes longPrefix = PlsqlPackages.create(Codes.class, dataSource, LONG_PREFIX);

			// act
			when(mocks.mock(Codes.class, CONVERTERS).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));
			when(mocks.mock(Codes.class, LONG_PREFIX).codeOf(BigDecimal.TEN)).thenReturn(new Code("B2"));

			// assert
			assertThat(shortPrefix.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
			assertThat(longPrefix.codeOf(BigDecimal.TEN)).isEqualTo(new Code("B2"));
		}

		@Test
		@DisplayName("two mocks of one routine bound two ways, by name and by position: refused, as for two interfaces")
		void one_routine_two_binds() {
			// arrange
			when(mocks.mock(ByName.class, BY_NAME).calculate("CE", "SP")).thenReturn(new BigDecimal("10"));

			// act, assert
			assertThatThrownBy(() -> when(mocks.mock(ByName.class).calculate("CE", "SP"))
					.thenReturn(new BigDecimal("20")))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("FREIGHTS.CALCULATE is stubbed in this test through interfaces that bind it"
							+ " differently")
					.hasMessageContaining("stub a routine through one interface in a test");
		}

		@Test
		@DisplayName("without settings and without Spring, the defaults: a mock of a proxy bound by name binds by"
				+ " position")
		void without_settings_the_defaults() {
			// arrange
			ByName freights = PlsqlPackages.create(ByName.class, dataSource, BY_NAME);

			// act
			when(mocks.mock(ByName.class).calculate("CE", "SP")).thenReturn(new BigDecimal("10"));

			// assert
			assertThatThrownBy(() -> freights.calculate("CE", "SP"))
					.isInstanceOf(PlsqlRoutineRaisedException.class)
					.hasMessageContaining("no stub matches the arguments [\"SP\",\"CE\"]");
		}

		@Test
		@DisplayName("refuses null settings")
		void null_settings() {
			assertThatThrownBy(() -> mocks.mock(Codes.class, null))
					.isInstanceOf(NullPointerException.class)
					.hasMessage("settings");
		}
	}

	// ---------------------------------------------------------------- Spring

	/** An application whose interfaces are created with its settings, as beans. */
	@Configuration
	static class Application {

		@Bean(destroyMethod = "") // the pool is shared by every test class of the module
		DataSource dataSource() {
			return pool;
		}

		@Bean
		ByName byName(DataSource dataSource) {
			return SpringPlsqlPackages.create(ByName.class, dataSource, BY_NAME);
		}

		@Bean
		Codes codes(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(Application.class)
	@EnablePlsqlMocks
	static class BeanSample {

		@Autowired PlsqlMocks mocks;
		@Autowired ByName byName;
		@Autowired Codes codes;

		@Test
		void bind_by_name() {
			when(mocks.mock(ByName.class).calculate("CE", "SP")).thenReturn(new BigDecimal("10"));
			when(mocks.mock(ByName.class).calculate("SP", "CE")).thenReturn(new BigDecimal("20"));

			assertThat(byName.calculate("CE", "SP")).isEqualByComparingTo("10");
		}

		@Test
		void converter() {
			when(mocks.mock(Codes.class).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			assertThat(codes.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
		}

		@Test
		void given_settings_win() {
			when(mocks.mock(ByName.class, PlsqlSettings.defaults()).calculate("CE", "SP"))
					.thenReturn(new BigDecimal("10"));

			assertThatThrownBy(() -> byName.calculate("CE", "SP"))
					.hasMessageContaining("no stub matches the arguments [\"SP\",\"CE\"]");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring: the settings of the bean of the interface; the ones given win")
	void spring_bean() {
		TestKit.run(BeanSample.class).assertStatistics(stats -> stats.started(3).succeeded(3));
	}

	/** No bean of the interface: its routine called from SQL, the converter in the context's settings. */
	@Configuration
	static class SettingsOnly {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		PlsqlSettings settings() {
			return CONVERTERS;
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(SettingsOnly.class)
	@EnablePlsqlMocks
	static class SettingsOnlySample {

		@Autowired PlsqlMocks mocks;

		@Test
		void converter() {
			when(mocks.mock(Codes.class).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			assertThat(codeOfOneInSql()).isEqualTo("C-A1");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, no bean of the interface: the context's PlsqlSettings")
	void spring_settings_bean() {
		TestKit.run(SettingsOnlySample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	/** Two beans of one interface, made with the same settings. */
	@Configuration
	static class TwoAlike {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		Codes first(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
		}

		@Bean
		Codes second(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(TwoAlike.class)
	@EnablePlsqlMocks
	static class TwoAlikeSample {

		@Autowired PlsqlMocks mocks;

		@Test
		void converter() {
			when(mocks.mock(Codes.class).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			assertThat(codeOfOneInSql()).isEqualTo("C-A1");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, two beans of the interface with the same settings: those")
	void spring_two_beans_alike() {
		TestKit.run(TwoAlikeSample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	/** Two beans of one interface, one bound by name, the other by position. */
	@Configuration
	static class TwoDifferent {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		ByName byName(DataSource dataSource) {
			return SpringPlsqlPackages.create(ByName.class, dataSource, BY_NAME);
		}

		@Bean
		ByName byPosition(DataSource dataSource) {
			return SpringPlsqlPackages.create(ByName.class, dataSource);
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(TwoDifferent.class)
	@EnablePlsqlMocks
	static class TwoDifferentSample {

		@Autowired PlsqlMocks mocks;
		@Autowired ByName byName;

		@Test
		void refused_and_the_ways_out() {
			assertThatThrownBy(() -> mocks.mock(ByName.class))
					.isInstanceOf(IllegalStateException.class)
					.hasMessage("the context has 2 beans of " + ByName.class.getName() + " created with different"
							+ " settings, [byName, byPosition], and a mock binds and converts as one of them: mock the"
							+ " one the test stubs, as mocks.mock(bean), or give its settings, as mocks.mock("
							+ "ByName.class, settings)");

			when(mocks.mock(byName).calculate("CE", "SP")).thenReturn(new BigDecimal("10"));
			assertThat(byName.calculate("CE", "SP")).isEqualByComparingTo("10");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, two beans of the interface with different settings: refused, saying how")
	void spring_two_beans_different() {
		TestKit.run(TwoDifferentSample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	/**
	 * Two beans of one interface, each with converters of its own that convert alike: converters are told apart by
	 * identity, as a converter may hold state a mock cannot compare, so these count as different.
	 */
	@Configuration
	static class TwoEquivalent {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		Codes first(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource,
					PlsqlSettings.defaults().withConverters(PlsqlConverters.of(new CodeConverter())));
		}

		@Bean
		Codes second(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource,
					PlsqlSettings.defaults().withConverters(PlsqlConverters.of(new CodeConverter())));
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(TwoEquivalent.class)
	@EnablePlsqlMocks
	static class TwoEquivalentSample {

		@Autowired PlsqlMocks mocks;
		@Autowired Codes first;

		@Test
		void refused_and_the_ways_out() {
			assertThatThrownBy(() -> mocks.mock(Codes.class))
					.isInstanceOf(IllegalStateException.class)
					.hasMessage("the context has 2 beans of " + Codes.class.getName() + " created with different"
							+ " settings, [first, second], and a mock binds and converts as one of them: mock the"
							+ " one the test stubs, as mocks.mock(bean), or give its settings, as mocks.mock("
							+ "Codes.class, settings)");

			when(mocks.mock(first).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));
			assertThat(codeOfOneInSql()).isEqualTo("C-A1");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, two beans of the interface whose converters are distinct objects that convert"
			+ " alike: refused, as converters are compared by identity")
	void spring_two_beans_equivalent_converters() {
		TestKit.run(TwoEquivalentSample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	/** Two beans of one interface with the same settings, one of them {@code @Primary}. */
	@Configuration
	static class PrimaryAlike {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		@Primary
		Codes first(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
		}

		@Bean
		Codes second(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(PrimaryAlike.class)
	@EnablePlsqlMocks
	static class PrimaryAlikeSample {

		@Autowired PlsqlMocks mocks;

		@Test
		void converter() {
			when(mocks.mock(Codes.class).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			assertThat(codeOfOneInSql()).isEqualTo("C-A1");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, two beans of the interface with the same settings, one @Primary: those")
	void spring_two_beans_alike_one_primary() {
		TestKit.run(PrimaryAlikeSample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	/**
	 * Two beans of one interface with different settings, one of them {@code @Primary}: {@code @Primary} picks the bean
	 * injected by type, but the other still calls the same routine, the mocked one, so the mock does not pick by it.
	 */
	@Configuration
	static class PrimaryDifferent {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		@Primary
		ByName byName(DataSource dataSource) {
			return SpringPlsqlPackages.create(ByName.class, dataSource, BY_NAME);
		}

		@Bean
		ByName byPosition(DataSource dataSource) {
			return SpringPlsqlPackages.create(ByName.class, dataSource);
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(PrimaryDifferent.class)
	@EnablePlsqlMocks
	static class PrimaryDifferentSample {

		@Autowired PlsqlMocks mocks;
		@Autowired ByName primary;

		@Test
		void refused_and_the_ways_out() {
			assertThatThrownBy(() -> mocks.mock(ByName.class))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageStartingWith("the context has 2 beans of " + ByName.class.getName()
							+ " created with different settings, [byName, byPosition]");

			when(mocks.mock(primary).calculate("CE", "SP")).thenReturn(new BigDecimal("10"));
			assertThat(primary.calculate("CE", "SP")).isEqualByComparingTo("10");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, two beans of the interface with different settings, one @Primary: refused,"
			+ " as the other calls the mocked routine too")
	void spring_two_beans_different_one_primary() {
		TestKit.run(PrimaryDifferentSample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	/** Two beans of one interface, one following synonyms on error, the other not (#394). */
	@Configuration
	static class TwoFeatures {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		Codes following(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource, CONVERTERS);
		}

		@Bean
		Codes notFollowing(DataSource dataSource) {
			return SpringPlsqlPackages.create(Codes.class, dataSource,
					CONVERTERS.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false));
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(TwoFeatures.class)
	@EnablePlsqlMocks
	static class TwoFeaturesSample {

		@Autowired PlsqlMocks mocks;

		@Test
		void refused() {
			assertThatThrownBy(() -> mocks.mock(Codes.class))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageStartingWith("the context has 2 beans of " + Codes.class.getName()
							+ " created with different settings, [following, notFollowing]");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, two beans of the interface whose settings differ in a feature only: refused")
	void spring_two_beans_different_features() {
		TestKit.run(TwoFeaturesSample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}

	static final AtomicInteger LAZY_CREATED = new AtomicInteger();

	/**
	 * A lazy bean of the interface, not created by the time the test mocks it, and a bean of it that is not Penitent's,
	 * as a Mockito mock in its place would be: neither counts, and the context's settings apply.
	 */
	@Configuration
	static class LazyAndForeign {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		PlsqlSettings settings() {
			return CONVERTERS;
		}

		@Bean
		@Lazy
		Codes lazyCodes(DataSource dataSource) {
			LAZY_CREATED.incrementAndGet();
			return SpringPlsqlPackages.create(Codes.class, dataSource, BY_NAME);
		}

		@Bean
		ByName foreign() {
			return (destination, origin) -> BigDecimal.ZERO;
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(LazyAndForeign.class)
	@EnablePlsqlMocks
	static class LazyAndForeignSample {

		@Autowired PlsqlMocks mocks;

		@Test
		void lazy_not_created() {
			when(mocks.mock(Codes.class).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			assertThat(codeOfOneInSql()).isEqualTo("C-A1");
			assertThat(LAZY_CREATED).as("the lazy bean, never asked for").hasValue(0);
		}

		@Test
		void foreign_passed_over() {
			when(mocks.mock(ByName.class).calculate("CE", "SP")).thenReturn(new BigDecimal("10"));

			assertThat(PlsqlPackages.create(ByName.class, dataSource).calculate("CE", "SP"))
					.isEqualByComparingTo("10");
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring: a lazy bean not created is not created for it, and a bean that is not"
			+ " Penitent's is passed over")
	void spring_lazy_and_foreign() {
		LAZY_CREATED.set(0);
		TestKit.run(LazyAndForeignSample.class).assertStatistics(stats -> stats.started(2).succeeded(2));
	}

	/** An interface scanned by @EnablePlsqlPackages: a bean of Penitent's FactoryBean, with the context's settings. */
	@Configuration
	@EnablePlsqlPackages(basePackageClasses = ScannedCodes.class)
	static class Scanned {

		@Bean(destroyMethod = "")
		DataSource dataSource() {
			return pool;
		}

		@Bean
		PlsqlSettings settings() {
			return CONVERTERS;
		}
	}

	@ExtendWith(TestKit.OnlyThroughTheTestKit.class)
	@SpringJUnitConfig(Scanned.class)
	@EnablePlsqlMocks
	static class ScannedSample {

		@Autowired PlsqlMocks mocks;
		@Autowired ScannedCodes codes;

		@Test
		void converter() {
			when(mocks.mock(ScannedCodes.class).codeOf(BigDecimal.ONE)).thenReturn(new Code("A1"));

			assertThat(codes.codeOf(BigDecimal.ONE)).isEqualTo(new Code("A1"));
		}
	}

	@Test
	@DisplayName("mock(Class) in Spring, an interface @EnablePlsqlPackages scanned: its bean's settings")
	void spring_scanned() {
		TestKit.run(ScannedSample.class).assertStatistics(stats -> stats.started(1).succeeded(1));
	}
}
