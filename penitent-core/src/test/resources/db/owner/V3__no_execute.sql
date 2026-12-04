-- A function penitent_it_core sees, through DEBUG, but may not execute (#174): ALL_OBJECTS lists it, ALL_ARGUMENTS does
-- not, and Oracle's name resolution says it is not accessible.
CREATE FUNCTION NOEXEC_T(p_a NUMBER) RETURN NUMBER IS BEGIN RETURN 1; END;
/

GRANT DEBUG ON NOEXEC_T TO penitent_it_core;
