--
-- Names behind a database link, which Penitent does not follow (#75): synonyms to objects of another database, through
-- a link that does not exist, which CREATE SYNONYM allows, so that they are there on every image. A public synonym of
-- the same kind is created in OracleIntegrationTest. Calling through a link is #391.
--

CREATE SYNONYM REMOTE_PKG_SYN FOR remote_owner.some_pkg@penitent_no_such_link;

CREATE SYNONYM REMOTE_CHAIN_SYN FOR REMOTE_PKG_SYN;

CREATE SYNONYM REMOTE_FN_SYN FOR remote_owner.some_fn@penitent_no_such_link;

CREATE SYNONYM REMOTE_TYPE_SYN FOR remote_owner.some_t@penitent_no_such_link;

-- a synonym of a synonym of the first, which CREATE SYNONYM allows: following it must stop
CREATE SYNONYM CYCLE_SYN_A FOR CYCLE_SYN_B;

CREATE SYNONYM CYCLE_SYN_B FOR CYCLE_SYN_A;
