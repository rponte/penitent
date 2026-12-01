-- The examples of docs/types.md for a collection of BOOLEAN, which drivers 19 and 21 cannot send: a routine that takes
-- one, and the two ways around it, a wrapper that takes numbers and an anonymous block, measured with every driver.

CREATE OR REPLACE PACKAGE SURVEY_PKG AS

	TYPE answer_list_t IS TABLE OF BOOLEAN;

	FUNCTION tally(p_answers answer_list_t) RETURN VARCHAR2;              -- 'yes=2 no=1 blank=1'

	FUNCTION tally_numbers(p_answers SYS.ODCINUMBERLIST) RETURN VARCHAR2; -- 1, 0 or NULL for each answer

END SURVEY_PKG;
/

CREATE OR REPLACE PACKAGE BODY SURVEY_PKG AS

	FUNCTION tally(p_answers answer_list_t) RETURN VARCHAR2 IS
		l_yes NUMBER := 0;
		l_no NUMBER := 0;
		l_blank NUMBER := 0;
	BEGIN
		FOR i IN 1 .. p_answers.COUNT LOOP
			IF p_answers(i) THEN
				l_yes := l_yes + 1;
			ELSIF NOT p_answers(i) THEN
				l_no := l_no + 1;
			ELSE
				l_blank := l_blank + 1;
			END IF;
		END LOOP;
		RETURN 'yes=' || l_yes || ' no=' || l_no || ' blank=' || l_blank;
	END;

	FUNCTION tally_numbers(p_answers SYS.ODCINUMBERLIST) RETURN VARCHAR2 IS
		l_answers answer_list_t := answer_list_t();
	BEGIN
		FOR i IN 1 .. p_answers.COUNT LOOP
			l_answers.EXTEND;
			l_answers(i) := CASE p_answers(i) WHEN 1 THEN TRUE WHEN 0 THEN FALSE END;
		END LOOP;
		RETURN tally(l_answers);
	END;

END SURVEY_PKG;
/
