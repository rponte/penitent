package com.example.shop;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.annotation.Transactional;

import com.example.shop.scalars.Products;

import io.github.rponte.penitent.PlsqlOut;

/** The call log the README shows: the routine and its SQL at DEBUG, and in the tests the values at TRACE. */
@DemoTest
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Every call shows up in the log")
class CallLogTest {

	@Autowired Products products;

	@Test
	@DisplayName("the routine, its SQL, the values sent and read, and the time it took")
	void logs_the_call_and_its_values(CapturedOutput output) {
		// arrange
		PlsqlOut<Long> id = new PlsqlOut<>();
		products.addProduct("LG-001", "Wireless mouse", new BigDecimal("129.90"), null, id);

		// act
		products.nameOf(id.get());

		// assert
		assertThat(output.getOut())
				.contains("DEBUG", "Calling routine     : SHOP.PRODUCTS_PKG.NAME_OF <- Products.nameOf")
				.contains("-> SQL              : {? = call SHOP.PRODUCTS_PKG.NAME_OF(P_ID => ?)}")
				.contains("TRACE", "-> with bind values : P_ID=" + id.get())
				.contains("<- result           : 'Wireless mouse'")
				.containsPattern("<- completed {8}: \\d+ ms");
	}
}
