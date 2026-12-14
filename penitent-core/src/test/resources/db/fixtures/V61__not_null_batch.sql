--
-- A RECORD whose block reports 16 error entries, as many as a list the database may have cut (#479): 8 NOT NULL fields,
-- then 2 that take a NULL. NotNullFieldTest checks that the 2 are asked again, in a second round trip, and found free.
--

CREATE OR REPLACE PACKAGE FIXTURE_NOT_NULL_CUT AS

	TYPE eight_t IS RECORD (
		n1 NUMBER NOT NULL := 1, n2 NUMBER NOT NULL := 1, n3 NUMBER NOT NULL := 1, n4 NUMBER NOT NULL := 1,
		n5 NUMBER NOT NULL := 1, n6 NUMBER NOT NULL := 1, n7 NUMBER NOT NULL := 1, n8 NUMBER NOT NULL := 1,
		f9 NUMBER, f10 NUMBER
	);

	FUNCTION sum_of(p eight_t) RETURN NUMBER;

END FIXTURE_NOT_NULL_CUT;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NOT_NULL_CUT AS

	FUNCTION sum_of(p eight_t) RETURN NUMBER IS
	BEGIN
		RETURN p.n1 + p.n2 + p.n3 + p.n4 + p.n5 + p.n6 + p.n7 + p.n8 + NVL(p.f9, 0) + NVL(p.f10, 0);
	END;

END FIXTURE_NOT_NULL_CUT;
/
