-- A package penitent_it_core is not granted, named through its synonym (#75): Oracle's name resolution says it is not
-- accessible, as for a name that is not there.
CREATE PACKAGE NOGRANT_PKG AS
  FUNCTION answer RETURN NUMBER;
END NOGRANT_PKG;
/

CREATE PACKAGE BODY NOGRANT_PKG AS
  FUNCTION answer RETURN NUMBER IS BEGIN RETURN 1; END;
END NOGRANT_PKG;
/
