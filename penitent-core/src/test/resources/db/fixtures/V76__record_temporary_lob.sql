-- A temporary LOB that a routine puts in a RECORD, which Oracle and the driver free before it can be read, ORA-22922,
-- as plain JDBC shows (#529): the read fails, after the call, naming the field and saying what to do. A persistent LOB
-- in the same RECORD is read.
CREATE TABLE RECLOB_DOCS (id NUMBER PRIMARY KEY, body CLOB);

INSERT INTO RECLOB_DOCS VALUES (1, TO_CLOB('persisted'));

COMMIT;

CREATE OR REPLACE TYPE RECLOB_TEXTS AS TABLE OF CLOB;
/

CREATE OR REPLACE PACKAGE FIXTURE_RECORD_LOB AS
	TYPE TEXTS_REC IS RECORD (label VARCHAR2(20), c CLOB, n NCLOB);

	TYPE BYTES_REC IS RECORD (b BLOB);

	TYPE OUTER_REC IS RECORD (inner TEXTS_REC);

	TYPE LIST_REC IS RECORD (texts RECLOB_TEXTS);

	FUNCTION calls RETURN NUMBER;

	FUNCTION texts_of(v VARCHAR2) RETURN TEXTS_REC;

	PROCEDURE give_texts(v VARCHAR2, p OUT TEXTS_REC);

	FUNCTION bytes_of RETURN BYTES_REC;

	FUNCTION outer_of(v VARCHAR2) RETURN OUTER_REC;

	FUNCTION list_of(v VARCHAR2) RETURN LIST_REC;

	FUNCTION row_of(v VARCHAR2) RETURN RECLOB_DOCS%ROWTYPE;

	FUNCTION persisted RETURN TEXTS_REC;
END FIXTURE_RECORD_LOB;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_RECORD_LOB AS
	g_calls NUMBER := 0;

	FUNCTION calls RETURN NUMBER IS
	BEGIN
		RETURN g_calls;
	END;

	FUNCTION texts_of(v VARCHAR2) RETURN TEXTS_REC IS
		r TEXTS_REC;
	BEGIN
		g_calls := g_calls + 1;
		r.label := v;
		r.c := TO_CLOB(v);
		r.n := TO_NCLOB(v);
		RETURN r;
	END;

	PROCEDURE give_texts(v VARCHAR2, p OUT TEXTS_REC) IS
	BEGIN
		g_calls := g_calls + 1;
		p.label := v;
		p.c := TO_CLOB(v);
	END;

	FUNCTION bytes_of RETURN BYTES_REC IS
		r BYTES_REC;
	BEGIN
		g_calls := g_calls + 1;
		r.b := TO_BLOB(HEXTORAW('CAFE'));
		RETURN r;
	END;

	FUNCTION outer_of(v VARCHAR2) RETURN OUTER_REC IS
		r OUTER_REC;
	BEGIN
		g_calls := g_calls + 1;
		r.inner.c := TO_CLOB(v);
		RETURN r;
	END;

	FUNCTION list_of(v VARCHAR2) RETURN LIST_REC IS
		r LIST_REC;
	BEGIN
		g_calls := g_calls + 1;
		r.texts := RECLOB_TEXTS(TO_CLOB(v));
		RETURN r;
	END;

	FUNCTION row_of(v VARCHAR2) RETURN RECLOB_DOCS%ROWTYPE IS
		r RECLOB_DOCS%ROWTYPE;
	BEGIN
		g_calls := g_calls + 1;
		r.id := 2;
		r.body := TO_CLOB(v);
		RETURN r;
	END;

	FUNCTION persisted RETURN TEXTS_REC IS
		r TEXTS_REC;
	BEGIN
		g_calls := g_calls + 1;
		r.label := 'kept';
		SELECT body INTO r.c FROM RECLOB_DOCS WHERE id = 1;
		RETURN r;
	END;
END FIXTURE_RECORD_LOB;
/
