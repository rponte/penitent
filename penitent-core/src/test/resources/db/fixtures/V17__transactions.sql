--
-- Routines that write, for TransactionsTest: what a call commits, what a failure undoes, and which
-- connection each call uses. Each test writes under its own label, since what is committed stays.
--

-- from 12.1 on, an identity column; Oracle 11.2 has none, and numbers the events from a sequence, through a trigger,
-- instead (#684)
BEGIN
	IF DBMS_DB_VERSION.VERSION >= 12 THEN
		EXECUTE IMMEDIATE 'CREATE TABLE TX_EVENT (ID NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,'
			|| ' LABEL VARCHAR2(100) NOT NULL)';
	ELSE
		EXECUTE IMMEDIATE 'CREATE TABLE TX_EVENT (ID NUMBER PRIMARY KEY, LABEL VARCHAR2(100) NOT NULL)';
		EXECUTE IMMEDIATE 'CREATE SEQUENCE TX_EVENT_ID_SEQ';
		EXECUTE IMMEDIATE 'CREATE TRIGGER TX_EVENT_ID BEFORE INSERT ON TX_EVENT FOR EACH ROW'
			|| ' BEGIN :NEW.ID := TX_EVENT_ID_SEQ.NEXTVAL; END;';
	END IF;
END;
/

CREATE OR REPLACE PACKAGE TX_PKG AS

	PROCEDURE record_event(p_label VARCHAR2);
	PROCEDURE record_and_fail(p_label VARCHAR2);
	FUNCTION count_events(p_label VARCHAR2) RETURN NUMBER;
	PROCEDURE count_out(p_label VARCHAR2, p_count OUT NUMBER);
	FUNCTION events(p_label VARCHAR2) RETURN SYS_REFCURSOR;
	FUNCTION session_id RETURN NUMBER;

	-- routines that control the transaction themselves, as much legacy PL/SQL does
	PROCEDURE record_and_commit(p_label VARCHAR2);
	PROCEDURE record_and_rollback(p_label VARCHAR2);
	PROCEDURE record_autonomously(p_label VARCHAR2);
	FUNCTION events_after_commit(p_label VARCHAR2) RETURN SYS_REFCURSOR;

END TX_PKG;
/

CREATE OR REPLACE PACKAGE BODY TX_PKG AS

	PROCEDURE record_event(p_label VARCHAR2) IS
	BEGIN
		INSERT INTO TX_EVENT (LABEL) VALUES (p_label);
	END;

	-- writes, then fails: what the failure undoes is the question
	PROCEDURE record_and_fail(p_label VARCHAR2) IS
	BEGIN
		INSERT INTO TX_EVENT (LABEL) VALUES (p_label);
		RAISE_APPLICATION_ERROR(-20010, 'failed after writing ' || p_label);
	END;

	FUNCTION count_events(p_label VARCHAR2) RETURN NUMBER IS
		l_count NUMBER;
	BEGIN
		SELECT COUNT(*) INTO l_count FROM TX_EVENT WHERE LABEL = p_label;
		RETURN l_count;
	END;

	PROCEDURE count_out(p_label VARCHAR2, p_count OUT NUMBER) IS
	BEGIN
		p_count := count_events(p_label);
	END;

	FUNCTION events(p_label VARCHAR2) RETURN SYS_REFCURSOR IS
		l_cursor SYS_REFCURSOR;
	BEGIN
		OPEN l_cursor FOR SELECT ID, LABEL FROM TX_EVENT WHERE LABEL = p_label ORDER BY ID;
		RETURN l_cursor;
	END;

	FUNCTION session_id RETURN NUMBER IS
	BEGIN
		RETURN SYS_CONTEXT('USERENV', 'SID');
	END;

	PROCEDURE record_and_commit(p_label VARCHAR2) IS
	BEGIN
		INSERT INTO TX_EVENT (LABEL) VALUES (p_label);
		COMMIT;
	END;

	-- its own insert, and whatever the transaction did before the call, are undone
	PROCEDURE record_and_rollback(p_label VARCHAR2) IS
	BEGIN
		INSERT INTO TX_EVENT (LABEL) VALUES (p_label);
		ROLLBACK;
	END;

	-- the usual shape of an audit or log routine: a transaction of its own
	PROCEDURE record_autonomously(p_label VARCHAR2) IS
		PRAGMA AUTONOMOUS_TRANSACTION;
	BEGIN
		INSERT INTO TX_EVENT (LABEL) VALUES (p_label);
		COMMIT;
	END;

	FUNCTION events_after_commit(p_label VARCHAR2) RETURN SYS_REFCURSOR IS
		l_cursor SYS_REFCURSOR;
	BEGIN
		OPEN l_cursor FOR SELECT ID, LABEL FROM TX_EVENT WHERE LABEL = p_label ORDER BY ID;
		COMMIT;
		RETURN l_cursor;
	END;

END TX_PKG;
/
