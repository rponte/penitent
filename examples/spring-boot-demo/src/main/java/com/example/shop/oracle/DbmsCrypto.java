package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * {@code DBMS_CRYPTO}: a digest, a keyed digest, a cipher and random bytes, each a {@code RAW}, a {@code byte[]}. Its
 * algorithms are the package's constants, which only PL/SQL reads, so their values are here too, as Oracle documents
 * them. {@code PUBLIC} may not execute it: the schema is granted {@code EXECUTE} on it.
 *
 * <p>{@code HASH} and {@code MAC} take a {@code RAW}, a {@code BLOB} or a {@code CLOB}, and a {@code byte[]} fits the
 * first two alike, which Penitent refuses as ambiguous (#285): a {@code String} fits only the {@code CLOB}.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_CRYPTO.html">
 *      DBMS_CRYPTO, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_CRYPTO")
public interface DbmsCrypto {

	/** {@code DBMS_CRYPTO.HASH_SH256}: SHA-256. */
	int HASH_SH256 = 4;

	/** {@code DBMS_CRYPTO.HMAC_SH256}: HMAC with SHA-256. */
	int HMAC_SH256 = 3;

	/** AES with a 256-bit key, chained by blocks, padded as PKCS #5: {@code ENCRYPT_AES256 + CHAIN_CBC + PAD_PKCS5}. */
	int AES256_CBC_PKCS5 = 8 + 256 + 4096;

	/** The digest of the text's bytes in AL32UTF8, Java's UTF-8, by the algorithm {@code typ}: the version for a CLOB. */
	byte[] hash(String src, int typ);

	/** The digest of the text's bytes in AL32UTF8 keyed by {@code key}, by the algorithm {@code typ}. */
	byte[] mac(String src, int typ, byte[] key);

	/** {@code src} enciphered with {@code key}, by the cipher, chaining and padding {@code typ} adds up. */
	byte[] encrypt(byte[] src, int typ, byte[] key, byte[] iv);

	/** {@code numberBytes} bytes from Oracle's random number generator, fit for a key. */
	@PlsqlRoutine("RANDOMBYTES")
	byte[] randomBytes(int numberBytes);
}
