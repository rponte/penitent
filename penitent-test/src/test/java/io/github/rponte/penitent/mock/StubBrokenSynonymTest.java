package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub of a package through a synonym of a name that is not there (#75): refused as the call is, saying where the
 * synonym points, not as if the synonym were not there; with {@code FOLLOW_SYNONYMS_ON_ERROR} off, refused as the call
 * is too, with the generic message and its hint (#394).
 */
class StubBrokenSynonymTest {

	@PlsqlPackage("SBS_BROKEN_SYN")
	interface Broken {
		BigDecimal answer();
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		DataSource pool = TestDatabase.pool();
		TestDatabase.execute(pool,
				"CREATE OR REPLACE SYNONYM sbs_broken_syn FOR sbs_nothing_there_pkg");
		dataSource = PlsqlMocks.wrap(pool);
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

	@Test
	@DisplayName("a stub of a synonym of a package that is not there: refused saying where it points")
	void stub() {
		Throwable thrown = catchThrowable(() -> {
			Broken mock = mocks.mock(Broken.class);
			when(mock.answer()).thenReturn(BigDecimal.ONE);
		});
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("SBS_BROKEN_SYN is a synonym of ")
				.hasMessageContaining(".SBS_NOTHING_THERE_PKG, which is not a package this user may use")
				.hasMessageNotContaining("does not exist or is not visible");
	}

	private static final PlsqlSettings OFF = PlsqlSettings.defaults()
			.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false);

	private static final String HINT = ". If it is a synonym, enable PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR"
			+ " (penitent.features.follow-synonyms-on-error) to have Penitent say where it points";

	/** The message after the method it names, which the call and the stub name each in its own way. */
	private static String refusal(Runnable action) {
		Throwable thrown = catchThrowable(action::run);
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		String message = thrown.getMessage();
		return message.substring(message.indexOf("(): ") + 4);
	}

	@Test
	@DisplayName("the feature off, a stub of the application's proxy: refused as its call is, the generic message")
	void off_from_the_instance() {
		Broken broken = PlsqlPackages.create(Broken.class, dataSource, OFF);

		String call = refusal(broken::answer);
		String stub = refusal(() -> when(mocks.mock(broken).answer()).thenReturn(BigDecimal.ONE));

		assertThat(call).endsWith(".SBS_BROKEN_SYN does not exist or is not visible to this user" + HINT);
		assertThat(stub).isEqualTo(call);
	}

	@Test
	@DisplayName("the feature off, given to mock(Class, settings): refused as the call is")
	void off_given() {
		String call = refusal(PlsqlPackages.create(Broken.class, dataSource, OFF)::answer);
		String stub = refusal(() -> when(mocks.mock(Broken.class, OFF).answer()).thenReturn(BigDecimal.ONE));

		assertThat(stub).isEqualTo(call).endsWith(HINT);
	}

	@Test
	@DisplayName("the feature on, a stub of the application's proxy: refused as its call is, where it points")
	void on_from_the_instance() {
		Broken broken = PlsqlPackages.create(Broken.class, dataSource);

		String call = refusal(broken::answer);
		String stub = refusal(() -> when(mocks.mock(broken).answer()).thenReturn(BigDecimal.ONE));

		assertThat(call).contains("SBS_BROKEN_SYN is a synonym of ").doesNotContain(HINT);
		assertThat(stub).isEqualTo(call);
	}
}
