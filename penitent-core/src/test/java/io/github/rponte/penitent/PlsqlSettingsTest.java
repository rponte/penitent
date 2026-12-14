package io.github.rponte.penitent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlExceptionTranslator;

class PlsqlSettingsTest {

	record Code(String value) {
	}

	@Test
	@DisplayName("the defaults: no converters, by position, and the creator's translator")
	void defaults() {
		PlsqlSettings defaults = PlsqlSettings.defaults();

		assertThat(defaults.bind()).isEqualTo(PlsqlBind.BY_POSITION);
		assertThat(defaults.exceptionTranslator()).isEmpty();
		assertThat(defaults.converters()).hasToString("[]");
	}

	@Test
	@DisplayName("each with returns a new object, and the original does not change")
	void immutable() {
		PlsqlSettings defaults = PlsqlSettings.defaults();
		PlsqlExceptionTranslator translator = failure -> new IllegalStateException();
		PlsqlConverters converters = PlsqlConverters
				.of(PlsqlConverter.ofNullable(Code.class, String.class, Code::value, Code::new));

		PlsqlSettings changed = defaults.withBind(PlsqlBind.BY_NAME)
				.withExceptionTranslator(translator)
				.withConverters(converters);

		assertThat(changed.bind()).isEqualTo(PlsqlBind.BY_NAME);
		assertThat(changed.exceptionTranslator()).containsSame(translator);
		assertThat(changed.converters()).isSameAs(converters);
		assertThat(defaults.bind()).isEqualTo(PlsqlBind.BY_POSITION);
		assertThat(defaults.exceptionTranslator()).isEmpty();
		assertThat(PlsqlSettings.defaults()).isSameAs(defaults);
	}

	@Test
	@DisplayName("DEFAULT is not a setting: it is what the annotations use to defer to the settings")
	void default_bind_is_rejected() {
		assertThatThrownBy(() -> PlsqlSettings.defaults().withBind(PlsqlBind.DEFAULT))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("BY_POSITION or BY_NAME");
	}

	@Test
	@DisplayName("null is rejected with the name of what is missing")
	void nulls() {
		PlsqlSettings defaults = PlsqlSettings.defaults();

		assertThatThrownBy(() -> defaults.withBind(null)).hasMessage("bind");
		assertThatThrownBy(() -> defaults.withConverters(null)).hasMessage("converters");
		assertThatThrownBy(() -> defaults.withExceptionTranslator(null)).hasMessage("exceptionTranslator");
	}

	@Test
	@DisplayName("the annotations default to DEFAULT, so an interface that does not choose follows the settings")
	void annotations_default_to_settings() throws NoSuchMethodException {
		assertThat(PlsqlPackage.class.getMethod("bind").getDefaultValue()).isEqualTo(PlsqlBind.DEFAULT);
		assertThat(PlsqlSchema.class.getMethod("bind").getDefaultValue()).isEqualTo(PlsqlBind.DEFAULT);
	}

	@PlsqlPackage("ANY")
	interface Any {
		void any();
	}

	/** Never asked for anything: creating a proxy or a view reads nothing. */
	private static <T> T unused(Class<T> type) {
		return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type },
				(proxy, method, args) -> {
					throw new UnsupportedOperationException(method.getName());
				}));
	}

	@Test
	@DisplayName("a proxy keeps the settings it was created with, its translator set, and a view of it the same (#395)")
	void kept_by_the_proxy() {
		javax.sql.DataSource dataSource = unused(javax.sql.DataSource.class);
		PlsqlExceptionTranslator translator = failure -> new IllegalStateException();
		PlsqlSettings withTranslator = PlsqlSettings.defaults().withBind(PlsqlBind.BY_NAME)
				.withExceptionTranslator(translator);
		PlsqlSettings without = PlsqlSettings.defaults().withBind(PlsqlBind.BY_NAME);

		PlsqlSettings kept = io.github.rponte.penitent.internal.proxy.Views
				.handlerOf(PlsqlPackages.create(Any.class, dataSource, withTranslator)).settings();
		PlsqlSettings completed = io.github.rponte.penitent.internal.proxy.Views
				.handlerOf(PlsqlPackages.create(Any.class, dataSource, without)).settings();
		Any view = PlsqlPackages.using(PlsqlPackages.create(Any.class, dataSource, withTranslator),
				unused(java.sql.Connection.class));

		assertThat(kept).isSameAs(withTranslator);
		assertThat(completed.bind()).isEqualTo(PlsqlBind.BY_NAME);
		assertThat(completed.converters()).isSameAs(without.converters());
		assertThat(completed.exceptionTranslator()).get()
				.isInstanceOf(io.github.rponte.penitent.exception.DefaultPlsqlExceptionTranslator.class);
		assertThat(io.github.rponte.penitent.internal.proxy.Views.handlerOf(view).settings()).isSameAs(withTranslator);
	}

	@Test
	@DisplayName("each feature as its default says, in the defaults")
	void features_by_default() {
		assertThat(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR.enabledByDefault()).isTrue();
		for (PlsqlFeature feature : PlsqlFeature.values()) {
			assertThat(PlsqlSettings.defaults().isEnabled(feature)).as(feature.name())
					.isEqualTo(feature.enabledByDefault());
		}
	}

	@Test
	@DisplayName("withFeature takes the value, as one read from the environment, and the original does not change")
	void with_feature() {
		PlsqlSettings defaults = PlsqlSettings.defaults();
		boolean fromTheEnvironment = Boolean.parseBoolean("false");

		PlsqlSettings off = defaults.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, fromTheEnvironment);

		assertThat(off.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isFalse();
		assertThat(defaults.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isTrue();
		assertThat(off.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, true)
				.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isTrue();
		assertThat(off.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).as("off, still").isFalse();
		assertThat(defaults.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, true)).as("as it was")
				.isSameAs(defaults);
	}

	@Test
	@DisplayName("a feature is kept by every other with, in any order, and keeps the others")
	void feature_kept_by_the_other_withs() {
		PlsqlExceptionTranslator translator = failure -> new IllegalStateException();
		PlsqlConverters converters = PlsqlConverters
				.of(PlsqlConverter.ofNullable(Code.class, String.class, Code::value, Code::new));

		PlsqlSettings after = PlsqlSettings.defaults()
				.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false)
				.withBind(PlsqlBind.BY_NAME)
				.withConverters(converters)
				.withExceptionTranslator(translator);
		PlsqlSettings before = PlsqlSettings.defaults()
				.withBind(PlsqlBind.BY_NAME)
				.withConverters(converters)
				.withExceptionTranslator(translator)
				.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false);

		for (PlsqlSettings settings : java.util.List.of(after, before)) {
			assertThat(settings.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR)).isFalse();
			assertThat(settings.bind()).isEqualTo(PlsqlBind.BY_NAME);
			assertThat(settings.converters()).isSameAs(converters);
			assertThat(settings.exceptionTranslator()).containsSame(translator);
		}
	}

	@Test
	@DisplayName("a null feature is rejected, naming it")
	void null_feature() {
		assertThatThrownBy(() -> PlsqlSettings.defaults().withFeature(null, false))
				.isInstanceOf(NullPointerException.class).hasMessage("feature");
		assertThatThrownBy(() -> PlsqlSettings.defaults().isEnabled(null))
				.isInstanceOf(NullPointerException.class).hasMessage("feature");
	}

	@Test
	@DisplayName("toString shows every feature, on or off, so the state is never hidden")
	void features_in_to_string() {
		assertThat(PlsqlSettings.defaults()).hasToString("PlsqlSettings[converters=[], bind=BY_POSITION,"
				+ " exceptionTranslator=creator's default, features={FOLLOW_SYNONYMS_ON_ERROR=true,"
				+ " CHECK_NOT_NULL_RECORD_FIELDS=true}]");
		assertThat(PlsqlSettings.defaults().withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false))
				.hasToString("PlsqlSettings[converters=[], bind=BY_POSITION, exceptionTranslator=creator's default,"
						+ " features={FOLLOW_SYNONYMS_ON_ERROR=false, CHECK_NOT_NULL_RECORD_FIELDS=true}]");
		assertThat(PlsqlSettings.defaults().withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false)
				.withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, true).toString())
				.contains("features={FOLLOW_SYNONYMS_ON_ERROR=true,");
		for (PlsqlFeature feature : PlsqlFeature.values()) {
			assertThat(PlsqlSettings.defaults().toString()).as(feature.name()).contains(feature.name() + "=");
		}
	}
}
