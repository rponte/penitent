--
-- A composite of this schema as an OUT and an IN OUT, for a class whose @PlsqlType names it through a synonym or with
-- its schema (#313).
--
CREATE OR REPLACE PACKAGE FIXTURE_OWNER_OUT AS
	PROCEDURE make_address(p_street VARCHAR2, p_value OUT OWNER_ADDRESS_T);
	PROCEDURE renumber(p_value IN OUT OWNER_ADDRESS_T);
END FIXTURE_OWNER_OUT;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_OWNER_OUT AS
	PROCEDURE make_address(p_street VARCHAR2, p_value OUT OWNER_ADDRESS_T) IS
	BEGIN
		p_value := OWNER_ADDRESS_T(p_street, 1);
	END;

	PROCEDURE renumber(p_value IN OUT OWNER_ADDRESS_T) IS
	BEGIN
		p_value.num := p_value.num + 1;
	END;
END FIXTURE_OWNER_OUT;
/

GRANT EXECUTE ON FIXTURE_OWNER_OUT TO penitent_it_core;
