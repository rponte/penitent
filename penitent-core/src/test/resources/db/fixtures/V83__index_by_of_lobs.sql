--
-- An INDEX BY PLS_INTEGER of CLOBs, NCLOBs, BLOBs and OBJECTs with a CLOB, read and sent with its keys (#643), a CLOB
-- beyond 32 KB; read, Oracle 12.2 frees its LOBs first.
--

CREATE OR REPLACE PACKAGE FIXTURE_INDEX_BY_LOBS AS
	TYPE texts IS TABLE OF CLOB INDEX BY PLS_INTEGER;
	TYPE bytes IS TABLE OF BLOB INDEX BY PLS_INTEGER;
	TYPE national_texts IS TABLE OF NCLOB INDEX BY PLS_INTEGER;
	TYPE docs IS TABLE OF ATTR_CLOB_T INDEX BY PLS_INTEGER;

	FUNCTION texts_of RETURN texts;
	FUNCTION bytes_of RETURN bytes;
	FUNCTION seen_texts(p_value texts) RETURN VARCHAR2;
	FUNCTION seen_bytes(p_value bytes) RETURN VARCHAR2;
	PROCEDURE texts_out(p_value OUT texts);
	FUNCTION national_texts_of RETURN national_texts;
	FUNCTION docs_of RETURN docs;
END FIXTURE_INDEX_BY_LOBS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_INDEX_BY_LOBS AS
	FUNCTION texts_of RETURN texts IS
		l texts;
	BEGIN
		l(-5) := TO_CLOB('a');
		l(42) := TO_CLOB(RPAD('x', 32000, 'x')) || TO_CLOB(RPAD('y', 8000, 'y'));
		l(7) := NULL;
		RETURN l;
	END;

	FUNCTION bytes_of RETURN bytes IS
		l bytes;
	BEGIN
		l(3) := TO_BLOB(HEXTORAW('0102FF'));
		RETURN l;
	END;

	FUNCTION seen_texts(p_value texts) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || NVL(TO_CHAR(DBMS_LOB.GETLENGTH(p_value(l_i))), '-') || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION seen_bytes(p_value bytes) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || NVL(RAWTOHEX(DBMS_LOB.SUBSTR(p_value(l_i), 10, 1)), '-') || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	PROCEDURE texts_out(p_value OUT texts) IS BEGIN p_value := texts_of; END;

	FUNCTION national_texts_of RETURN national_texts IS
		l national_texts;
	BEGIN
		l(1) := TO_NCLOB('n');
		RETURN l;
	END;

	FUNCTION docs_of RETURN docs IS
		l docs;
	BEGIN
		l(2) := ATTR_CLOB_T(TO_CLOB('d'));
		RETURN l;
	END;
END FIXTURE_INDEX_BY_LOBS;
/
