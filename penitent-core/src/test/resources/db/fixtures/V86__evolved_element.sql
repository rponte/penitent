--
-- A collection of an OBJECT type evolved by ALTER TYPE (#653): the Oracle driver cannot describe one declared in a
-- package, ORA-01427 from its own metadata query, which finds a row for each of the element's versions. The element
-- alone and a schema collection of it work; a package collection of that schema collection, which ALTER TYPE ... CASCADE
-- evolved too, does not. Each routine that takes one says what PL/SQL received.
--

CREATE TYPE FIXTURE_EVOLVED_AGENT AS OBJECT (name VARCHAR2(30));
/

CREATE TYPE FIXTURE_EVOLVED_AGENTS AS TABLE OF FIXTURE_EVOLVED_AGENT;
/

ALTER TYPE FIXTURE_EVOLVED_AGENT ADD ATTRIBUTE (address VARCHAR2(100)) CASCADE;

CREATE OR REPLACE PACKAGE FIXTURE_EVOLVED AS
	TYPE agents IS TABLE OF FIXTURE_EVOLVED_AGENT INDEX BY PLS_INTEGER;
	TYPE agent_table IS TABLE OF FIXTURE_EVOLVED_AGENT;
	TYPE props IS RECORD (label VARCHAR2(10), members agents);
	TYPE agent_lists IS TABLE OF FIXTURE_EVOLVED_AGENTS INDEX BY PLS_INTEGER;

	FUNCTION seen_agent(p_value FIXTURE_EVOLVED_AGENT) RETURN VARCHAR2;
	FUNCTION seen_schema(p_value FIXTURE_EVOLVED_AGENTS) RETURN VARCHAR2;
	FUNCTION seen(p_value agents) RETURN VARCHAR2;
	FUNCTION seen_table(p_value agent_table) RETURN VARCHAR2;
	FUNCTION agents_of RETURN agents;
	PROCEDURE agents_out(p_value OUT agents);
	FUNCTION seen_props(p_value props) RETURN VARCHAR2;
	FUNCTION props_of(p_count NUMBER) RETURN props;
	FUNCTION seen_lists(p_value agent_lists) RETURN VARCHAR2;
END FIXTURE_EVOLVED;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_EVOLVED AS
	FUNCTION seen_agent(p_value FIXTURE_EVOLVED_AGENT) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_value.name || '@' || p_value.address;
	END;

	FUNCTION seen_schema(p_value FIXTURE_EVOLVED_AGENTS) RETURN VARCHAR2 IS
		r VARCHAR2(200) := p_value.COUNT || ':';
	BEGIN
		FOR i IN 1 .. p_value.COUNT LOOP
			r := r || ' ' || p_value(i).name || '@' || p_value(i).address;
		END LOOP;
		RETURN r;
	END;

	FUNCTION seen(p_value agents) RETURN VARCHAR2 IS
		r VARCHAR2(200) := p_value.COUNT || ':';
		i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE i IS NOT NULL LOOP
			r := r || ' ' || i || '=' || p_value(i).name;
			i := p_value.NEXT(i);
		END LOOP;
		RETURN r;
	END;

	FUNCTION seen_table(p_value agent_table) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_value.COUNT || ':';
	END;

	FUNCTION agents_of RETURN agents IS
		l agents;
	BEGIN
		l(1) := FIXTURE_EVOLVED_AGENT('A', 'here');
		RETURN l;
	END;

	PROCEDURE agents_out(p_value OUT agents) IS
	BEGIN
		p_value := agents_of;
	END;

	FUNCTION seen_props(p_value props) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_value.label;
	END;

	FUNCTION props_of(p_count NUMBER) RETURN props IS
		r props;
	BEGIN
		r.label := 'L';
		FOR i IN 1 .. p_count LOOP
			r.members(i) := FIXTURE_EVOLVED_AGENT('A' || i, NULL);
		END LOOP;
		RETURN r;
	END;

	FUNCTION seen_lists(p_value agent_lists) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_value.COUNT || ':';
	END;
END FIXTURE_EVOLVED;
/
