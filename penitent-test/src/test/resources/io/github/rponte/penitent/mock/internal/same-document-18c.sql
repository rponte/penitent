    FUNCTION l_penitent_utf8(p_text CLOB) RETURN BLOB IS
      l_bytes   BLOB;
      l_to      INTEGER := 1;
      l_from    INTEGER := 1;
      l_context INTEGER := SYS.DBMS_LOB.DEFAULT_LANG_CTX;
      l_warning INTEGER;
    BEGIN
      IF NVL(SYS.DBMS_LOB.GETLENGTH(p_text), 0) = 0 THEN
        RETURN NULL;
      END IF;
      SYS.DBMS_LOB.CREATETEMPORARY(l_bytes, TRUE, SYS.DBMS_LOB.CALL);
      SYS.DBMS_LOB.CONVERTTOBLOB(l_bytes, p_text, SYS.DBMS_LOB.LOBMAXSIZE, l_to, l_from, NLS_CHARSET_ID('AL32UTF8'),
        l_context, l_warning);
      RETURN l_bytes;
    END l_penitent_utf8;
    FUNCTION l_penitent_same_object(p_a JSON_OBJECT_T, p_b JSON_OBJECT_T) RETURN BOOLEAN;
    FUNCTION l_penitent_same_array(p_a JSON_ARRAY_T, p_b JSON_ARRAY_T) RETURN BOOLEAN;

    FUNCTION l_penitent_same_text(p_a CLOB, p_b CLOB) RETURN BOOLEAN IS
    BEGIN
      RETURN NVL(SYS.DBMS_LOB.GETLENGTH(p_a), 0) = NVL(SYS.DBMS_LOB.GETLENGTH(p_b), 0)
        AND (NVL(SYS.DBMS_LOB.GETLENGTH(p_a), 0) = 0 OR SYS.DBMS_LOB.COMPARE(p_a, p_b) = 0);
    END l_penitent_same_text;

    FUNCTION l_penitent_same_member(p_a JSON_OBJECT_T, p_b JSON_OBJECT_T, p_key VARCHAR2) RETURN BOOLEAN IS
      l_a JSON_ELEMENT_T := p_a.get(p_key);
      l_b JSON_ELEMENT_T := p_b.get(p_key);
    BEGIN
      IF l_a IS NULL OR l_b IS NULL THEN
        RETURN FALSE;
      ELSIF l_a.is_Object THEN
        RETURN l_b.is_Object AND l_penitent_same_object(TREAT(l_a AS JSON_OBJECT_T), TREAT(l_b AS JSON_OBJECT_T));
      ELSIF l_a.is_Array THEN
        RETURN l_b.is_Array AND l_penitent_same_array(TREAT(l_a AS JSON_ARRAY_T), TREAT(l_b AS JSON_ARRAY_T));
      ELSIF l_a.is_String THEN
        RETURN l_b.is_String AND l_penitent_same_text(p_a.get_Clob(p_key), p_b.get_Clob(p_key));
      ELSIF l_a.is_Number THEN
        RETURN l_b.is_Number AND p_a.get_Number(p_key) = p_b.get_Number(p_key);
      ELSIF l_a.is_True THEN
        RETURN l_b.is_True;
      ELSIF l_a.is_False THEN
        RETURN l_b.is_False;
      END IF;
      RETURN l_a.is_Null AND l_b.is_Null;
    END l_penitent_same_member;

    FUNCTION l_penitent_same_item(p_a JSON_ARRAY_T, p_b JSON_ARRAY_T, p_index PLS_INTEGER) RETURN BOOLEAN IS
      l_a JSON_ELEMENT_T := p_a.get(p_index);
      l_b JSON_ELEMENT_T := p_b.get(p_index);
    BEGIN
      IF l_a IS NULL OR l_b IS NULL THEN
        RETURN FALSE;
      ELSIF l_a.is_Object THEN
        RETURN l_b.is_Object AND l_penitent_same_object(TREAT(l_a AS JSON_OBJECT_T), TREAT(l_b AS JSON_OBJECT_T));
      ELSIF l_a.is_Array THEN
        RETURN l_b.is_Array AND l_penitent_same_array(TREAT(l_a AS JSON_ARRAY_T), TREAT(l_b AS JSON_ARRAY_T));
      ELSIF l_a.is_String THEN
        RETURN l_b.is_String AND l_penitent_same_text(p_a.get_Clob(p_index), p_b.get_Clob(p_index));
      ELSIF l_a.is_Number THEN
        RETURN l_b.is_Number AND p_a.get_Number(p_index) = p_b.get_Number(p_index);
      ELSIF l_a.is_True THEN
        RETURN l_b.is_True;
      ELSIF l_a.is_False THEN
        RETURN l_b.is_False;
      END IF;
      RETURN l_a.is_Null AND l_b.is_Null;
    END l_penitent_same_item;

    FUNCTION l_penitent_same_object(p_a JSON_OBJECT_T, p_b JSON_OBJECT_T) RETURN BOOLEAN IS
      l_keys JSON_KEY_LIST := p_a.get_Keys;
    BEGIN
      IF p_a.get_Size != p_b.get_Size THEN
        RETURN FALSE;
      ELSIF l_keys IS NULL THEN
        -- 12.2 gives no list for an empty object
        RETURN TRUE;
      END IF;
      FOR l_index IN 1 .. l_keys.COUNT LOOP
        IF NOT p_b.has(l_keys(l_index)) OR NOT l_penitent_same_member(p_a, p_b, l_keys(l_index)) THEN
          RETURN FALSE;
        END IF;
      END LOOP;
      RETURN TRUE;
    END l_penitent_same_object;

    FUNCTION l_penitent_same_array(p_a JSON_ARRAY_T, p_b JSON_ARRAY_T) RETURN BOOLEAN IS
    BEGIN
      IF p_a.get_Size != p_b.get_Size THEN
        RETURN FALSE;
      END IF;
      FOR l_index IN 0 .. p_a.get_Size - 1 LOOP
        IF NOT l_penitent_same_item(p_a, p_b, l_index) THEN
          RETURN FALSE;
        END IF;
      END LOOP;
      RETURN TRUE;
    END l_penitent_same_array;

    FUNCTION l_penitent_same_document(p_came_in CLOB, p_expected CLOB) RETURN BOOLEAN IS
      l_came_in  JSON_OBJECT_T;
      l_expected JSON_OBJECT_T;
    BEGIN
      IF p_came_in IS NULL OR p_expected IS NULL THEN
        RETURN FALSE;
      END IF;
      l_came_in := JSON_OBJECT_T.parse(l_penitent_utf8('{"v":' || p_came_in || '}'));
      l_expected := JSON_OBJECT_T.parse(l_penitent_utf8('{"v":' || p_expected || '}'));
      RETURN l_came_in.get_Size = 1 AND l_expected.get_Size = 1
        AND l_penitent_same_member(l_came_in, l_expected, 'v');
    EXCEPTION
      WHEN OTHERS THEN
        RETURN FALSE;
    END l_penitent_same_document;
