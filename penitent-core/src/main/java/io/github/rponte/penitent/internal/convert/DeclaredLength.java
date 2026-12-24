package io.github.rponte.penitent.internal.convert;

import java.sql.Connection;

import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A text or bytes longer than an attribute, a field, a column (#431) or a collection's element (#458) declares, refused
 * before the call, counted as Oracle counts it:
 *
 * <ul>
 * <li><b>{@code CHAR} semantics</b>, as {@code VARCHAR2(10 CHAR)}: characters, an emoji one, as {@code LENGTH}
 * counts it in AL32UTF8. The driver checked bytes, up to four a character in AL32UTF8, so that 18 characters reached
 * the routine, held by an attribute of 10; and in a single-byte set, as WE8DEC, it refused them with
 * {@code ORA-17072}, naming nothing.</li>
 * <li><b>{@code BYTE} semantics</b>, as {@code VARCHAR2(10 BYTE)} or a {@code CHAR(5)} by default: bytes in the
 * database's character set, as the driver converts the text; where it cannot be counted, the driver's check is
 * left.</li>
 * <li><b>{@code NVARCHAR2} and {@code NCHAR}</b>: characters of UTF-16, an emoji two, as {@code LENGTH} counts it
 * in AL16UTF16, measured on 23ai; Java's {@code String.length()}.</li>
 * <li><b>{@code RAW}</b>: bytes.</li>
 * </ul>
 *
 * <p>Blanks count, at the end too, as the driver counts them. Nothing is cut or padded either way: measured on 12.2
 * and 26ai, a longer value was refused by the driver or arrived whole, so this is about one rule and a clear message
 * on every character set, not a loss.
 */
public final class DeclaredLength {

	private DeclaredLength() {
	}

	/**
	 * Fails if {@code sent}, the value going to {@code target}, is longer than {@code target} declares, naming
	 * {@code what}, as {@code "VC of APP.T_OBJ"} or {@code "element 2 of APP.NAMES_T"}. Nothing for a target without a
	 * declared length, or none.
	 */
	public static void requireWithin(Object sent, OracleScalar target, Where what, Connection connection) {
		Integer declared = target == null ? null : target.length();
		if (declared == null || sent == null || !target.isSized()) {
			return;
		}
		if (sent instanceof byte[] bytes) {
			if (target.isRaw() && bytes.length > declared) {
				throw refused(what, target, bytes.length + " bytes");
			}
			return;
		}
		if (!(sent instanceof String text) || !target.isText()) {
			return;
		}
		if (target.isNationalText()) {
			if (text.length() > declared) {
				throw refused(what, target, text.length() + " characters"
						+ (hasSupplementary(text) ? ", an emoji or another character beyond U+FFFF counting two" : ""));
			}
		} else if ("C".equals(target.charUsed())) {
			// a character is one or two Java chars: fewer chars than declared fit, whatever they are
			if (text.length() > declared) {
				int characters = text.codePointCount(0, text.length());
				if (characters > declared) {
					throw refused(what, target, characters + " characters");
				}
			}
		} else if ((long) text.length() * 4 > declared) {
			// a Java char is at most four bytes, as in ZHS32GB18030, three in AL32UTF8: a short text fits, uncounted
			long bytes = DatabaseCharset.bytesIn(text, io.github.rponte.penitent.internal.dialect.Session.of(connection).charset(connection));
			if (bytes > declared) {
				throw refused(what, target, bytes + " bytes in the database's character set");
			}
		}
	}

	private static boolean hasSupplementary(String text) {
		return text.codePoints().anyMatch(Character::isSupplementaryCodePoint);
	}

	private static PlsqlMappingException refused(Where what, OracleScalar target, String size) {
		return new PlsqlMappingException(what.shown() + " is " + target.declaredWithArticle() + ", and the value has " + size
				+ ", more than it holds: shorten it in Java, as the routine expects, or declare it longer");
	}
}
