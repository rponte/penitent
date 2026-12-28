package com.example.shop.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

import com.example.shop.DemoTest;
import com.example.shop.oracle.messaging.EnqueueOptions;

/**
 * Example 8, a queue with several consumers: {@link OrderNotices} enqueues an {@link OrderNotice} on
 * {@code ORDER_NOTICES} for the subscribers it names, and each one, {@code SHIPPING} or {@code BILLING}, dequeues its
 * own copy by its name; one named by none goes to every subscriber. The recipients cross as {@code SYS.AQ$_RECIPIENTS},
 * which the package copies into {@code RECIPIENT_LIST}: that field itself, mapped on {@code DBMS_AQ} directly, is
 * refused, as the driver cannot describe it. Each test leaves the queue empty for both subscribers.
 */
@DemoTest
@DisplayName("A queue with several consumers: OrderNotices sent to the subscribers named, each reading its own copy")
class OrderNoticesTest {

	static final OrderNotice SHIPPED = new OrderNotice(81L, "shipped");

	@Autowired OrderNotices notices;
	@Autowired DataSource dataSource;

	@AfterEach
	void an_empty_queue() {
		for (String subscriber : List.of("SHIPPING", "BILLING")) {
			while (notices.nextNotice(subscriber, 0).isPresent()) {
				// drained
			}
		}
	}

	@Test
	@DisplayName("a notice for SHIPPING is read by SHIPPING only, with a message id")
	void to_one_subscriber() {
		// arrange
		byte[] id = notices.notify(SHIPPED, "SHIPPING");

		// act
		Optional<OrderNotice> shipping = notices.nextNotice("SHIPPING", 1);
		Optional<OrderNotice> billing = notices.nextNotice("BILLING", 0);

		// assert
		assertThat(id).hasSize(16);
		assertThat(shipping).contains(SHIPPED);
		assertThat(billing).isEmpty();
	}

	@Test
	@DisplayName("a notice for both subscribers is read by each, once")
	void to_both_subscribers() {
		// arrange
		notices.notify(SHIPPED, List.of(Recipient.named("SHIPPING"), Recipient.named("BILLING")));

		// act
		Optional<OrderNotice> shipping = notices.nextNotice("SHIPPING", 1);
		Optional<OrderNotice> billing = notices.nextNotice("BILLING", 1);

		// assert
		assertThat(shipping).contains(SHIPPED);
		assertThat(billing).contains(SHIPPED);
		assertThat(notices.nextNotice("SHIPPING", 0)).isEmpty();
	}

	@Test
	@DisplayName("a notice that names no one goes to every subscriber")
	void to_every_subscriber() {
		// arrange
		notices.notify(SHIPPED);

		// act
		Optional<OrderNotice> shipping = notices.nextNotice("SHIPPING", 1);
		Optional<OrderNotice> billing = notices.nextNotice("BILLING", 1);

		// assert
		assertThat(shipping).contains(SHIPPED);
		assertThat(billing).contains(SHIPPED);
	}

	/** {@code DBMS_AQ.MESSAGE_PROPERTIES_T} with its {@code RECIPIENT_LIST} mapped, which the driver cannot send. */
	@PlsqlIgnoreAttributes(value = { "PRIORITY", "ATTEMPTS", "EXCEPTION_QUEUE", "ENQUEUE_TIME", "STATE", "SENDER_ID",
			"ORIGINAL_MSGID", "SIGNATURE", "TRANSACTION_GROUP", "USER_PROPERTY", "SHARDID" }, writesNull = true)
	record Addressed(int delay, int expiration, String correlation, int deliveryMode,
			List<Recipient> recipientList) {
	}

	@PlsqlPackage("DBMS_AQ")
	interface Addressing {
		void enqueue(String queueName, EnqueueOptions enqueueOptions, Addressed messageProperties,
				Map<String, Object> payload, PlsqlOut<byte[]> msgid);
	}

	@Test
	@DisplayName("RECIPIENT_LIST mapped on DBMS_AQ directly is refused by validate, naming the field and the way out")
	void recipient_list_refused() {
		// arrange
		Addressing addressing = PlsqlPackages.create(Addressing.class, dataSource);

		// act, assert
		assertThatThrownBy(() -> PlsqlPackages.validate(addressing)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("RECIPIENT_LIST of SYS.DBMS_AQ.MESSAGE_PROPERTIES_T: SYS.DBMS_AQ.AQ$_RECIPIENT_LIST_T,"
						+ " a collection declared in a package, of SYS.AQ$_AGENT")
				.hasMessageContaining("ORA-01427");
	}
}
