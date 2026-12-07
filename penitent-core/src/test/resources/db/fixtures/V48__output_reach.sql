--
-- A block that reaches into an output's placeholder, with a field or an element (#370). Oracle does not carry such a
-- reach back, but for a method called as a statement of its own, and a field of an element: an OBJECT with a member
-- procedure that changes it, and a procedure that fills an OUT argument, to call through one.
--

CREATE TYPE REACH_NAMED_T AS OBJECT
(
	NAME  VARCHAR2(10),
	MEMBER PROCEDURE set_name(p_name VARCHAR2)
);
/

CREATE TYPE BODY REACH_NAMED_T AS
	MEMBER PROCEDURE set_name(p_name VARCHAR2) IS
	BEGIN
		self.name := p_name;
	END;
END;
/

CREATE OR REPLACE PACKAGE FIXTURE_OUTPUT_REACH AS
	PROCEDURE fill_text(p_value OUT VARCHAR2);
END FIXTURE_OUTPUT_REACH;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_OUTPUT_REACH AS
	PROCEDURE fill_text(p_value OUT VARCHAR2) IS
	BEGIN
		p_value := 'SP';
	END;
END FIXTURE_OUTPUT_REACH;
/
