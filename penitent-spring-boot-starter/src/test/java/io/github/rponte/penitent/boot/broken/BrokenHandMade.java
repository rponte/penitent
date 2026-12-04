package io.github.rponte.penitent.boot.broken;

import io.github.rponte.penitent.PlsqlBlock;

/**
 * Created by hand as a bean, outside any scan: a nested type, which the scan skips. Its block names a placeholder no
 * parameter has, which validate refuses without a database.
 */
public final class BrokenHandMade {

	private BrokenHandMade() {
	}

	public interface Reports {

		@PlsqlBlock("begin :result := :absent; end;")
		int handMade(int other);
	}
}
