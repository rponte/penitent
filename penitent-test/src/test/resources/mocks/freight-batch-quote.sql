-- Replaces the body of FREIGHT_BATCH, its quote answering 1, its state kept as in the real one (#57).
CREATE OR REPLACE PACKAGE BODY freight_batch AS
  g_batch NUMBER;

  PROCEDURE open_batch(p_id NUMBER) IS
  BEGIN
    g_batch := p_id;
  END open_batch;

  FUNCTION add_item(p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    IF g_batch IS NULL THEN
      RAISE_APPLICATION_ERROR(-20057, 'no batch open');
    END IF;
    RETURN g_batch;
  END add_item;

  FUNCTION quote(p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN 1;
  END quote;
END freight_batch;
/
