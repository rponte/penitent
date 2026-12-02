package com.example.shop.transactions;

import java.sql.PreparedStatement;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * The orders, through plain SQL with a {@code JdbcTemplate}: inside a {@code @Transactional} method it runs on the
 * transaction's connection, the same as the routines of {@link Stock}, and commits or rolls back with them.
 */
@Repository
public class OrderRepository {

	static final String INSERT = "INSERT INTO orders (customer_id) VALUES (?)";

	private final JdbcTemplate jdbc;

	OrderRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A new order of the customer, {@code OPEN}; its id. */
	public long create(long customerId) {
		KeyHolder key = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement insert = connection.prepareStatement(INSERT, new String[] { "ID" });
			insert.setLong(1, customerId);
			return insert;
		}, key);
		return key.getKey().longValue();
	}
}
