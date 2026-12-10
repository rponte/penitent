package io.github.rponte.penitent;

/**
 * A behavior an application turns on or off, through {@link PlsqlSettings#withFeature(PlsqlFeature, boolean)}. Each
 * feature carries its default, the one that suits most applications.
 *
 * <pre>{@code
 * PlsqlSettings settings = PlsqlSettings.defaults()
 *         .withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false);
 * }</pre>
 *
 * <p>A feature is a boolean choice of behavior with a real, measured trade-off, such as failing fast against a clearer
 * message. Anything else is not a feature: a setting with more than two values has a {@code with} method of its own,
 * as {@link PlsqlSettings#withBind(PlsqlBind)} does, and a behavior with no trade-off is not a choice to offer. Names
 * are affirmative, so that {@code withFeature(X, false)} never reads as a double negative.
 */
public enum PlsqlFeature {

	/**
	 * On a package, a routine or a type whose name does not resolve, follows the synonyms of that name in
	 * {@code ALL_SYNONYMS} to say where it points: to an object of another database, through a link, to a name that is
	 * not there, or into a cycle of synonyms. On by default.
	 *
	 * <p>It costs one query a synonym followed, on the error path only, and a failing name is not cached, so each call
	 * pays it again: a few milliseconds on 19c and 26ai, but about 60 ms a failing name on 21c, where
	 * {@code ALL_SYNONYMS} is slow, and about 42,000 blocks a synonym on 12.2. Before 19c it is read with
	 * {@code NLS_COMP} and {@code NLS_SORT} in binary, the session's own values put back, as a session that compares
	 * linguistically read about 660,000 there (#415). Off, the error is the generic one, "does not exist or is not visible to this user",
	 * with a hint to turn this on, and no query is made: for calls and for {@link PlsqlPackages#validate(Object)} alike.
	 * A name with {@code @link} written in it, or a synonym whose link Oracle reached, is still refused as behind a
	 * database link, which takes no query of {@code ALL_SYNONYMS}.
	 *
	 * <p>Spring Boot: {@code penitent.features.follow-synonyms-on-error}.
	 */
	FOLLOW_SYNONYMS_ON_ERROR(true);

	private final boolean enabledByDefault;

	PlsqlFeature(boolean enabledByDefault) {
		this.enabledByDefault = enabledByDefault;
	}

	/** Whether {@link PlsqlSettings#defaults()} has it on. */
	public boolean enabledByDefault() {
		return enabledByDefault;
	}
}
