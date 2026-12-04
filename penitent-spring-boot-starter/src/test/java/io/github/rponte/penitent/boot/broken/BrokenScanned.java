package io.github.rponte.penitent.boot.broken;

import io.github.rponte.penitent.PlsqlBlock;

/** Registered by an {@code @EnablePlsqlPackages}; its block names a placeholder no parameter has, which validate refuses without a database. */
public interface BrokenScanned {

	@PlsqlBlock("begin :result := :missing; end;")
	int scanned(int other);
}
