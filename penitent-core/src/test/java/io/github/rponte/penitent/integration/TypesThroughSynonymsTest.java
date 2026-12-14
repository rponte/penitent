package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * A routine whose types are named through synonyms, public or private, as PL/SQL code usually names another
 * schema's types (#287). The dictionary records the synonym, {@code PUBLIC}'s or the routine schema's, in
 * {@code ALL_ARGUMENTS}, in an attribute's type and in a collection's element, and the type is found behind it, as
 * PL/SQL found it.
 */
class TypesThroughSynonymsTest extends OracleIntegrationTest {

	record Entry(Integer id, String name) {
	}

	record Address(String street, Integer num) {
	}

	record Holder(Address publicAddress, Address privateAddress, List<String> names) {
	}

	record Wrap(Entry publicEntry, Entry privateEntry) {
	}

	record Item(Integer id, String name) {
	}

	/** The attributes 19c has as well: {@code SHARDID} came after it. */
	@PlsqlIgnoreAttributes(value = { "RECIPIENT_LIST", "SENDER_ID", "SIGNATURE", "USER_PROPERTY", "SHARDID" },
			writesNull = true)
	record MessageProperties(Integer priority, Integer delay, Integer expiration, String correlation,
			Integer attempts, String exceptionQueue, java.time.LocalDateTime enqueueTime, Integer state,
			byte[] originalMsgid, String transactionGroup, Integer deliveryMode) {
	}

	@PlsqlPackage("FIXTURE_TYPE_SYNONYMS")
	interface Synonyms {
		Entry publicEntry(Entry in, PlsqlOut<Entry> out, PlsqlOut<Entry> inOut);

		Entry privateEntry(Entry in, PlsqlOut<Entry> out, PlsqlOut<Entry> inOut);

		Entry entryAgain(Entry in);

		Item item(Item in);

		Address publicAddress(Address in, PlsqlOut<Address> out);

		Address privateAddress(Address in, PlsqlOut<Address> out);

		List<String> publicNames(List<String> in, PlsqlOut<List<String>> out);

		List<String> privateNames(List<String> in);

		List<Entry> publicEntryList(List<Entry> in);

		Holder holder(Holder in);

		List<Address> addresses(List<Address> in);

		Wrap wrap(Wrap in);

		List<Entry> entries(List<Entry> in);

		MessageProperties aqProperties(MessageProperties in, PlsqlOut<MessageProperties> out,
				PlsqlOut<MessageProperties> inOut);
	}

	/** A table's {@code %ROWTYPE} through a synonym of a synonym (#414). */
	@PlsqlPackage("FIXTURE_ROWTYPE_CHAIN")
	interface Chain {
		Item item(Item in);
	}

	private final Synonyms synonyms = pkg(Synonyms.class);

	private static final Entry ENTRY = new Entry(7, "seven");
	private static final Address ADDRESS = new Address("Street A", 1);

	@Test
	@DisplayName("every method is validated, each type found behind its synonym")
	void validates() {
		assertThatCode(() -> PlsqlPackages.validate(synonyms)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("a package's RECORD through a public synonym: IN, OUT, IN OUT and return value")
	void record_through_a_public_synonym() {
		PlsqlOut<Entry> out = new PlsqlOut<>();
		PlsqlOut<Entry> inOut = PlsqlOut.of(new Entry(1, "one"));
		assertThat(synonyms.publicEntry(ENTRY, out, inOut)).isEqualTo(ENTRY);
		assertThat(out.get()).isEqualTo(ENTRY);
		assertThat(inOut.get()).isEqualTo(new Entry(2, "one"));
	}

	@Test
	@DisplayName("a package's RECORD through a private synonym, and through a synonym of it")
	void record_through_a_private_synonym() {
		PlsqlOut<Entry> out = new PlsqlOut<>();
		PlsqlOut<Entry> inOut = PlsqlOut.of(new Entry(1, "one"));
		assertThat(synonyms.privateEntry(ENTRY, out, inOut)).isEqualTo(ENTRY);
		assertThat(out.get()).isEqualTo(ENTRY);
		assertThat(inOut.get()).isEqualTo(new Entry(2, "one"));
		assertThat(synonyms.entryAgain(ENTRY)).isEqualTo(ENTRY);
	}

	@Test
	@DisplayName("a table's %ROWTYPE through a private synonym")
	void rowtype() {
		assertThat(synonyms.item(new Item(3, "three"))).isEqualTo(new Item(3, "three"));
	}

	@Test
	@DisplayName("a table's %ROWTYPE through a synonym of a synonym")
	void rowtype_through_a_chain() {
		Chain chain = pkg(Chain.class);

		assertThat(chain.item(new Item(4, "four"))).isEqualTo(new Item(4, "four"));
		assertThatCode(() -> PlsqlPackages.validate(chain)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("an OBJECT through a public and a private synonym")
	void object() {
		PlsqlOut<Address> out = new PlsqlOut<>();
		assertThat(synonyms.publicAddress(ADDRESS, out)).isEqualTo(ADDRESS);
		assertThat(out.get()).isEqualTo(ADDRESS);
		assertThat(synonyms.privateAddress(ADDRESS, out)).isEqualTo(ADDRESS);
	}

	@Test
	@DisplayName("a SQL collection through a public and a private synonym, and a package's collection")
	void collections() {
		PlsqlOut<List<String>> out = new PlsqlOut<>();
		assertThat(synonyms.publicNames(List.of("a", "b"), out)).containsExactly("a", "b");
		assertThat(out.get()).containsExactly("a", "b");
		assertThat(synonyms.privateNames(List.of("c"))).containsExactly("c");
		assertThat(synonyms.publicEntryList(List.of(ENTRY))).containsExactly(ENTRY);
	}

	@Test
	@DisplayName("synonyms inside: an OBJECT's attributes, a RECORD's fields, a collection's elements")
	void inside_composites() {
		Holder holder = new Holder(ADDRESS, new Address("Street B", 2), List.of("x"));
		assertThat(synonyms.holder(holder)).isEqualTo(holder);
		assertThat(synonyms.addresses(List.of(ADDRESS))).containsExactly(ADDRESS);
		Wrap wrap = new Wrap(ENTRY, new Entry(8, "eight"));
		assertThat(synonyms.wrap(wrap)).isEqualTo(wrap);
		assertThat(synonyms.entries(List.of(ENTRY))).containsExactly(ENTRY);
	}

	@Test
	@DisplayName("DBMS_AQ.MESSAGE_PROPERTIES_T through DBMS_AQ's public synonym: IN, OUT, IN OUT and return value")
	void record_of_oracle_through_its_public_synonym() {
		// DELAY, EXPIRATION and DELIVERY_MODE are NOT NULL, given the values the record starts with (#436)
		MessageProperties properties = new MessageProperties(3, 0, -1, "order-7", null, null, null, null, null, null,
				1);
		PlsqlOut<MessageProperties> out = new PlsqlOut<>();
		PlsqlOut<MessageProperties> inOut = PlsqlOut.of(properties);
		assertThat(synonyms.aqProperties(properties, out, inOut).correlation()).isEqualTo("order-7");
		assertThat(out.get().priority()).isEqualTo(3);
		assertThat(inOut.get().priority()).isEqualTo(4);
		assertThat(BigDecimal.valueOf(inOut.get().expiration())).isEqualByComparingTo("-1");
	}
}
