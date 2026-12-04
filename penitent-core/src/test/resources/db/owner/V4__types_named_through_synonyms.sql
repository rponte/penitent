-- Types of another schema that penitent_it_core's code names through synonyms, public and private (#287): the dictionary
-- records the synonym, not the type, in ALL_ARGUMENTS, in an attribute's type and in a collection's element.

CREATE TYPE SYN_ADDRESS_T AS OBJECT
(
	STREET  VARCHAR2(60),
	NUM     NUMBER(6)
);
/

CREATE TYPE SYN_NAMES_T AS TABLE OF VARCHAR2(60);
/

CREATE OR REPLACE PACKAGE SYN_TYPES_PKG AS

	TYPE entry_t IS RECORD (ID NUMBER(10), NAME VARCHAR2(60));
	TYPE entry_list_t IS TABLE OF entry_t;

END SYN_TYPES_PKG;
/

CREATE TABLE SYN_ITEM_T
(
	ID    NUMBER(10),
	NAME  VARCHAR2(60)
);

GRANT SELECT ON SYN_ITEM_T TO penitent_it_core;
GRANT EXECUTE ON SYN_ADDRESS_T TO penitent_it_core;
GRANT EXECUTE ON SYN_NAMES_T TO penitent_it_core;
GRANT EXECUTE ON SYN_TYPES_PKG TO penitent_it_core;
