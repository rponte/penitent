-- A synonym to a function of another owner that this user sees but may not execute: owner/V3__no_execute.sql.
CREATE SYNONYM NOEXEC FOR penitent_it_core_owner.NOEXEC_T;

-- A function this user may execute, which raises ORA-01031 itself: its error is the routine's, not a name that does
-- not resolve (#341).
CREATE FUNCTION NOEXEC_RAISES(p_a NUMBER) RETURN NUMBER IS
  e_insufficient EXCEPTION;
  PRAGMA EXCEPTION_INIT(e_insufficient, -1031);
BEGIN
  RAISE e_insufficient;
END;
/
