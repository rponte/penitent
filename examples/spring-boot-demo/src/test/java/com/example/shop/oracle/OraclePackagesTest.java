package com.example.shop.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 8, Oracle's own packages: interfaces for packages the schema does not own, named as PL/SQL names them, each
 * with its happy path and one alternative. {@code @Transactional}, so that the calls of a test share a connection, and
 * with it the session's state, a seed, a module or {@code DBMS_OUTPUT}'s buffer.
 */
@DemoTest
@Transactional
@DisplayName("Oracle's own packages: what the database already has, called as the application's own")
class OraclePackagesTest {

	@Autowired DbmsUtility utility;
	@Autowired DbmsRandom random;
	@Autowired DbmsLob lob;
	@Autowired UtlRaw raw;
	@Autowired UtlMatch match;
	@Autowired DbmsAssert asserts;
	@Autowired DbmsApplicationInfo applicationInfo;
	@Autowired DbmsMetadata metadata;
	@Autowired DbmsOutput output;
	@Autowired JsonObjects jsonObjects;
	@Autowired DbmsCrypto crypto;

	@Test
	@DisplayName("DBMS_UTILITY: a hash in its range, the same for the same name")
	void dbms_utility_hash() {
		// act
		long hash = utility.getHashValue("MOUSE-81", 1, 1000);

		// assert
		assertThat(hash).isBetween(1L, 1000L).isEqualTo(utility.getHashValue("MOUSE-81", 1, 1000));
	}

	@Test
	@DisplayName("DBMS_UTILITY: the call stack, with the call itself as an anonymous block")
	void dbms_utility_call_stack() {
		// act
		String stack = utility.formatCallStack();

		// assert
		assertThat(stack).contains("PL/SQL Call Stack").contains("anonymous block");
	}

	@Test
	@DisplayName("DBMS_RANDOM: the overloads of VALUE, picked by the Java signature")
	void dbms_random_value() {
		// act
		BigDecimal dice = random.value(BigDecimal.ONE, BigDecimal.valueOf(7));
		BigDecimal fraction = random.value();

		// assert
		assertThat(dice).isGreaterThanOrEqualTo(BigDecimal.ONE).isLessThan(BigDecimal.valueOf(7));
		assertThat(fraction).isGreaterThanOrEqualTo(BigDecimal.ZERO).isLessThan(BigDecimal.ONE);
	}

	@Test
	@DisplayName("DBMS_RANDOM: a seed is the session's, so the same seed repeats the text on the same connection")
	void dbms_random_seed() {
		// act
		random.seed("penitent");
		String first = random.string("U", 8);
		random.seed("penitent");
		String again = random.string("U", 8);

		// assert
		assertThat(first).matches("[A-Z]{8}").isEqualTo(again);
	}

	@Test
	@DisplayName("DBMS_LOB: a String picks the CLOB overload and a byte[] the BLOB one, above 32 KB")
	void dbms_lob_overloads() {
		// arrange
		String text = "x".repeat(100_000) + "END";
		byte[] data = new byte[70_000];

		// act, assert
		assertThat(lob.getLength(text)).isEqualTo(100_003);
		assertThat(lob.getLength(data)).isEqualTo(70_000);
		assertThat(lob.instr(text, "END")).isEqualTo(100_001);
		assertThat(lob.substr(text, 3, 100_001)).isEqualTo("END");
	}

	@Test
	@DisplayName("DBMS_LOB: past the end, NULL as null, and a pattern not found as 0")
	void dbms_lob_past_the_end() {
		// act, assert
		assertThat(lob.substr("short", 3, 100)).isNull();
		assertThat(lob.instr("short", "long")).isZero();
	}

	@Test
	@DisplayName("UTL_RAW: a RAW as a byte[], both ways")
	void utl_raw() {
		// act
		byte[] bytes = raw.castToRaw("Penitent");
		byte[] masked = raw.bitXor(bytes, bytes);

		// assert
		assertThat(bytes).isEqualTo("Penitent".getBytes(StandardCharsets.UTF_8));
		assertThat(raw.castToVarchar2(bytes)).isEqualTo("Penitent");
		assertThat(masked).containsOnly(0);
	}

	@Test
	@DisplayName("UTL_MATCH: how alike two names are")
	void utl_match() {
		// act, assert
		assertThat(match.editDistance("kitten", "sitting")).isEqualTo(3);
		assertThat(match.jaroWinklerSimilarity("MARTHA", "MARHTA")).isEqualTo(96);
	}

	@Test
	@DisplayName("UTL_MATCH: a null text is sent as NULL, and the routine answers -1")
	void utl_match_null() {
		// act, assert
		assertThat(match.editDistance("kitten", null)).isEqualTo(-1);
	}

	@Test
	@DisplayName("DBMS_ASSERT: a simple SQL name and a literal, as dynamic SQL would take them")
	void dbms_assert() {
		// act, assert
		assertThat(asserts.simpleSqlName("orders")).isEqualTo("orders");
		assertThat(asserts.enquoteLiteral("O''Brien")).isEqualTo("'O''Brien'");
	}

	@Test
	@DisplayName("DBMS_ASSERT: what it refuses, a name, a schema, a quote left alone, is the routine's error")
	void dbms_assert_refuses() {
		// act, assert
		assertThatThrownBy(() -> asserts.simpleSqlName("orders; drop table orders"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(44003));
		assertThatThrownBy(() -> asserts.schemaName("NO_SUCH_SCHEMA"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(44001));
		assertThatThrownBy(() -> asserts.enquoteLiteral("O'Brien"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(6502));
	}

	@Test
	@DisplayName("DBMS_APPLICATION_INFO: a module and an action set, and read back through two OUTs")
	void dbms_application_info() {
		// arrange
		PlsqlOut<String> module = new PlsqlOut<>();
		PlsqlOut<String> action = new PlsqlOut<>();

		// act
		applicationInfo.setModule("shop", "checkout");
		applicationInfo.readModule(module, action);

		// assert
		assertThat(module.get()).isEqualTo("shop");
		assertThat(action.get()).isEqualTo("checkout");
		applicationInfo.setModule(null, null);
	}

	@Test
	@DisplayName("DBMS_APPLICATION_INFO: the client's information set, and read back through an OUT")
	void dbms_application_info_client_info() {
		// arrange
		PlsqlOut<String> clientInfo = new PlsqlOut<>();

		// act
		applicationInfo.setClientInfo("web, customer 42");
		applicationInfo.readClientInfo(clientInfo);

		// assert
		assertThat(clientInfo.get()).isEqualTo("web, customer 42");
		applicationInfo.setClientInfo(null);
	}

	@Test
	@DisplayName("DBMS_APPLICATION_INFO: nothing set reads as null")
	void dbms_application_info_nothing_set() {
		// arrange
		PlsqlOut<String> clientInfo = new PlsqlOut<>();
		applicationInfo.setClientInfo(null);

		// act
		applicationInfo.readClientInfo(clientInfo);

		// assert
		assertThat(clientInfo.get()).isNull();
	}

	@Test
	@DisplayName("DBMS_METADATA: a package's DDL, as a CLOB read into a String, the DEFAULTs left out")
	void dbms_metadata() {
		// act
		String ddl = metadata.getDdl("PACKAGE", "SHIPPING_PKG");

		// assert
		assertThat(ddl).contains("CREATE OR REPLACE").contains("PACKAGE \"SHOP\".\"SHIPPING_PKG\"");
	}

	@Test
	@DisplayName("DBMS_METADATA: an object that does not exist is the routine's error, ORA-31603")
	void dbms_metadata_not_found() {
		// act, assert
		assertThatThrownBy(() -> metadata.getDdl("PACKAGE", "NO_SUCH_PKG"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(31603));
	}

	@Test
	@DisplayName("DBMS_OUTPUT: lines written, and read back one per call on the same connection")
	void dbms_output() {
		// arrange
		output.enable(null);
		output.putLine("first");
		output.putLine("second");

		// act
		List<String> lines = new ArrayList<>();
		PlsqlOut<String> line = new PlsqlOut<>();
		PlsqlOut<Integer> status = new PlsqlOut<>();
		for (output.getLine(line, status); status.get() == 0; output.getLine(line, status)) {
			lines.add(line.get());
		}

		// assert
		assertThat(lines).containsExactly("first", "second");
	}

	@Test
	@DisplayName("DBMS_OUTPUT: an empty buffer is a status of 1, and a null line")
	void dbms_output_empty() {
		// arrange
		output.enable(null);
		PlsqlOut<String> line = new PlsqlOut<>();
		PlsqlOut<Integer> status = new PlsqlOut<>();

		// act
		output.getLine(line, status);

		// assert
		assertThat(status.get()).isEqualTo(1);
		assertThat(line.get()).isNull();
	}

	@Test
	@DisplayName("DBMS_OUTPUT: GET_LINES, its VARRAY version named by @PlsqlType, up to the lines asked for")
	void dbms_output_get_lines() {
		// arrange
		output.putLines(List.of("first", "second", "third"));
		PlsqlOut<List<String>> lines = new PlsqlOut<>();
		PlsqlOut<Integer> count = PlsqlOut.of(2);

		// act
		output.getLines(lines, count);

		// assert
		assertThat(count.get()).isEqualTo(2);
		assertThat(lines.get()).containsExactly("first", "second");
	}

	@Test
	@DisplayName("DBMS_OUTPUT through blocks: all the lines written in one call, and read back in another")
	void dbms_output_all_lines() {
		// act
		output.putLines(List.of("first", "second", "third"));
		List<String> lines = output.getLines();

		// assert
		assertThat(lines).containsExactly("first", "second", "third");
		assertThat(output.getLines()).as("the buffer, emptied").isEmpty();
	}

	@Test
	@DisplayName("DBMS_OUTPUT through blocks: no lines written reads as an empty list")
	void dbms_output_no_lines() {
		// arrange
		output.putLines(List.of());

		// act
		List<String> lines = output.getLines();

		// assert
		assertThat(lines).isEmpty();
	}

	@Test
	@DisplayName("JSON_OBJECT_T through a block: a key set on a document")
	void json_object_t() {
		// act
		PlsqlJson document = jsonObjects.withKey(PlsqlJson.of("{\"sku\":\"MOUSE-81\"}"), "stock", "5");

		// assert
		assertThat(document).isEqualTo(PlsqlJson.of("{\"sku\":\"MOUSE-81\",\"stock\":\"5\"}"));
	}

	@Test
	@DisplayName("JSON_OBJECT_T through a block: a document that is not an object is the block's error")
	void json_object_t_not_an_object() {
		// act, assert
		assertThatThrownBy(() -> jsonObjects.withKey(PlsqlJson.of("[1, 2]"), "stock", "5"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(40587));
	}

	@Test
	@DisplayName("DBMS_CRYPTO: a SHA-256 digest of a text, the same as Java's of its UTF-8 bytes")
	void dbms_crypto_hash() throws GeneralSecurityException {
		// arrange
		String text = "order 81, paid in São Paulo";

		// act
		byte[] digest = crypto.hash(text, DbmsCrypto.HASH_SH256);

		// assert
		assertThat(digest)
				.isEqualTo(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	@DisplayName("DBMS_CRYPTO: an HMAC-SHA256 with a key, the same as Java's")
	void dbms_crypto_mac() throws GeneralSecurityException {
		// arrange
		String text = "order 81, paid in São Paulo";
		byte[] key = "the webhook's secret".getBytes(StandardCharsets.UTF_8);
		Mac java = Mac.getInstance("HmacSHA256");
		java.init(new SecretKeySpec(key, "HmacSHA256"));

		// act
		byte[] mac = crypto.mac(text, DbmsCrypto.HMAC_SH256, key);

		// assert
		assertThat(mac).isEqualTo(java.doFinal(text.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	@DisplayName("DBMS_CRYPTO: enciphered with AES in the database, with its random key, deciphered in Java")
	void dbms_crypto_encrypt() throws GeneralSecurityException {
		// arrange
		byte[] key = crypto.randomBytes(32);
		byte[] iv = crypto.randomBytes(16);
		byte[] card = "4111 1111 1111 1111".getBytes(StandardCharsets.UTF_8);

		// act
		byte[] enciphered = crypto.encrypt(card, DbmsCrypto.AES256_CBC_PKCS5, key, iv);

		// assert
		Cipher java = Cipher.getInstance("AES/CBC/PKCS5Padding");
		java.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
		assertThat(key).hasSize(32);
		assertThat(enciphered).isNotEqualTo(card);
		assertThat(java.doFinal(enciphered)).isEqualTo(card);
	}

	@Test
	@DisplayName("DBMS_CRYPTO: a key too short for the cipher, Oracle's error with its code")
	void dbms_crypto_short_key() {
		// arrange
		byte[] key = crypto.randomBytes(8);

		// act, assert
		assertThatThrownBy(() -> crypto.encrypt(new byte[] { 1 }, DbmsCrypto.AES256_CBC_PKCS5, key, null))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(28234));
	}
}
