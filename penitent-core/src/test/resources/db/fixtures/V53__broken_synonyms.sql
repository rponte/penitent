--
-- Synonyms of this database that lead to nothing a call can use (#75): to a name that is not there, through a synonym
-- of such a synonym, to a table, to a package not granted, and into a cycle (CYCLE_SYN_A, V52). A public one of the
-- same kind is created in OracleIntegrationTest.
--

CREATE SYNONYM BROKEN_PKG_SYN FOR BROKEN_NOTHING_PKG;

CREATE SYNONYM BROKEN_CHAIN_SYN FOR BROKEN_PKG_SYN;

CREATE SYNONYM BROKEN_FN_SYN FOR BROKEN_NOTHING_FN;

CREATE SYNONYM BROKEN_TYPE_SYN FOR BROKEN_NOTHING_T;

CREATE TABLE BROKEN_A_TABLE (id NUMBER);

CREATE SYNONYM TABLE_AS_PKG_SYN FOR BROKEN_A_TABLE;

CREATE SYNONYM NOGRANT_PKG_SYN FOR penitent_it_core_owner.NOGRANT_PKG;

CREATE SYNONYM INTO_CYCLE_SYN FOR CYCLE_SYN_A;
