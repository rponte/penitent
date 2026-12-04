package io.github.rponte.penitent;

import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * The name of a parameter: the {@code :name} of a {@link PlsqlBlock}, or the Oracle name of a
 * routine's parameter with {@link PlsqlBind#BY_NAME}, such as
 * {@code @PlsqlParam("P_RLIST_PRODUCT_TYPE")}.
 *
 * <p>It is for code not compiled with {@code -parameters}, or when the name in the database differs
 * from the Java name. On a routine with {@link PlsqlBind#BY_POSITION}, the library's default, the
 * parameters bind by position, so it is checked instead: it must name the parameter at its position,
 * in the version of an overload that the types chose, or the method is refused at its first call and
 * in {@code validate}, naming both. A rename in the database then fails, instead of passing unnoticed.
 *
 * <p>It says which parameter; {@link PlsqlType} says which Oracle type. Neither is ignored: where the
 * library does not need one to decide, it checks it.
 */
@Retention(RUNTIME)
@Target(PARAMETER)
public @interface PlsqlParam {

	String value();
}
