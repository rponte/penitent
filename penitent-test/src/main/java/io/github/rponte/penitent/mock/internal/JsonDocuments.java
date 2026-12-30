package io.github.rponte.penitent.mock.internal;

/**
 * Whether two JSON texts are the same document, told in PL/SQL, the same on every version (#345): as
 * {@code JSON_EQUAL} tells it from 18c on, which 12.2 lacks, and which the mocks used before. Its object members in
 * any order, a number by its value, so that {@code 1}, {@code 1.0} and {@code 1e0} are one, a string by its
 * characters, escaped or not, an array's elements in their order; lax syntax taken, as {@code IS JSON} takes it by
 * default; a text that is not JSON, or SQL {@code NULL}, the same as nothing. Measured against {@code JSON_EQUAL} on
 * 19c, 21c and 26ai, and on 12.2, in {@code JsonDocumentsTest}.
 *
 * <p>Through {@code JSON_OBJECT_T} and {@code JSON_ARRAY_T}, from 12.2 on, parsed from the text's AL32UTF8 bytes:
 * from a {@code CLOB}, 12.2 refuses a character beyond ASCII with {@code ORA-40441} when the database's character set
 * is not Unicode, though {@code IS JSON} takes it; from a {@code BLOB}, which its JSON types read as UTF-8, it reads
 * it. A string compared by {@code get_Clob} from 18c on, and by its UTF-8 bytes before, as {@link #sameDocument}
 * says. Each text is wrapped in an object, as {@code parse} takes no scalar at the top.
 */
final class JsonDocuments {

	private JsonDocuments() {
	}

	/**
	 * Whether two JSON texts are the same document, told in Java, as {@link #sameDocument} tells it in PL/SQL, for
	 * Oracle 11.2, which has no JSON in the database (#707): parsed by the driver's parser, an object's members in any
	 * order, a number by its value, a string by its characters, an array's elements in order; {@code cameIn} SQL
	 * {@code NULL} none. Measured against the PL/SQL on 12.2 and later in {@code JsonDocumentsTest}.
	 *
	 * @throws io.github.rponte.penitent.internal.convert.ScalarCodec.ConversionException when the parser does not read
	 *         {@code cameIn}, which PL/SQL may: lax syntax, or a number beyond Oracle's {@code NUMBER}, or no JSON
	 */
	static boolean same(String cameIn, String expected) {
		if (cameIn == null) {
			return false;
		}
		io.github.rponte.penitent.internal.convert.JsonCodec.requireValid(cameIn);
		return same(io.github.rponte.penitent.internal.convert.JsonCodec.document(cameIn),
				io.github.rponte.penitent.internal.convert.JsonCodec.document(expected));
	}

	private static boolean same(Object a, Object b) {
		if (a instanceof java.util.Map<?, ?> first && b instanceof java.util.Map<?, ?> second) {
			if (first.size() != second.size()) {
				return false;
			}
			for (java.util.Map.Entry<?, ?> member : first.entrySet()) {
				if (!second.containsKey(member.getKey()) || !same(member.getValue(), second.get(member.getKey()))) {
					return false;
				}
			}
			return true;
		}
		if (a instanceof java.util.List<?> first && b instanceof java.util.List<?> second) {
			if (first.size() != second.size()) {
				return false;
			}
			for (int i = 0; i < first.size(); i++) {
				if (!same(first.get(i), second.get(i))) {
					return false;
				}
			}
			return true;
		}
		if (a instanceof java.math.BigDecimal first && b instanceof java.math.BigDecimal second) {
			return first.compareTo(second) == 0;
		}
		return java.util.Objects.equals(a, b);
	}

	/**
	 * {@code l_penitent_utf8}: a text as its AL32UTF8 bytes, in a temporary {@code BLOB} freed at the end of the call;
	 * {@code NULL} for {@code NULL} or an empty text.
	 */
	static final String UTF8 = """
			    FUNCTION l_penitent_utf8(p_text CLOB) RETURN BLOB IS
			      l_bytes   BLOB;
			      l_to      INTEGER := 1;
			      l_from    INTEGER := 1;
			      l_context INTEGER := DBMS_LOB.DEFAULT_LANG_CTX;
			      l_warning INTEGER;
			    BEGIN
			      IF NVL(DBMS_LOB.GETLENGTH(p_text), 0) = 0 THEN
			        RETURN NULL;
			      END IF;
			      DBMS_LOB.CREATETEMPORARY(l_bytes, TRUE, DBMS_LOB.CALL);
			      DBMS_LOB.CONVERTTOBLOB(l_bytes, p_text, DBMS_LOB.LOBMAXSIZE, l_to, l_from, NLS_CHARSET_ID('AL32UTF8'),
			        l_context, l_warning);
			      RETURN l_bytes;
			    END l_penitent_utf8;
			""";

	/**
	 * {@code l_penitent_same_document(p_came_in CLOB, p_expected CLOB) RETURN BOOLEAN}, with the functions it calls,
	 * for the declarations of a block or a subprogram: from 18c on, a string compared by {@code get_Clob}; before, by
	 * its UTF-8 bytes (#381).
	 *
	 * <p>On 12.2 in {@code AL32UTF8}, {@code get_Clob} gives an empty {@code CLOB}, without an error, for a string past
	 * 512 characters whose start is ASCII, so that any two such strings were the same. {@code JSON_OBJECT_T.get_Blob}
	 * gives a string's UTF-8 bytes whole, measured up to 100,000 characters, in {@code AL32UTF8} and in
	 * {@code WE8DEC}; {@code JSON_ARRAY_T.get_Blob} fails with {@code ORA-24805}, or, as a procedure, gives the same
	 * wrong reads, so an array's string is put in an object to be read. From 21c on {@code get_Blob} gives
	 * {@code NULL} for a string, so the bytes are only before 18c.
	 */
	static String sameDocument(boolean byBytes) {
		return byBytes ? SAME_DOCUMENT_BY_BYTES : SAME_DOCUMENT;
	}

	private static final String DECLARED = """
			    FUNCTION l_penitent_same_object(p_a JSON_OBJECT_T, p_b JSON_OBJECT_T) RETURN BOOLEAN;
			    FUNCTION l_penitent_same_array(p_a JSON_ARRAY_T, p_b JSON_ARRAY_T) RETURN BOOLEAN;

			    FUNCTION l_penitent_same_text(p_a CLOB, p_b CLOB) RETURN BOOLEAN IS
			    BEGIN
			      RETURN NVL(DBMS_LOB.GETLENGTH(p_a), 0) = NVL(DBMS_LOB.GETLENGTH(p_b), 0)
			        AND (NVL(DBMS_LOB.GETLENGTH(p_a), 0) = 0 OR DBMS_LOB.COMPARE(p_a, p_b) = 0);
			    END l_penitent_same_text;

			""";

	/** Before 18c, the strings by their UTF-8 bytes: see {@link #sameDocument}. */
	private static final String BY_BYTES = """
			    FUNCTION l_penitent_same_bytes(p_a BLOB, p_b BLOB) RETURN BOOLEAN IS
			    BEGIN
			      RETURN NVL(DBMS_LOB.GETLENGTH(p_a), 0) = NVL(DBMS_LOB.GETLENGTH(p_b), 0)
			        AND (NVL(DBMS_LOB.GETLENGTH(p_a), 0) = 0 OR DBMS_LOB.COMPARE(p_a, p_b) = 0);
			    END l_penitent_same_bytes;

			    FUNCTION l_penitent_item_bytes(p_a JSON_ARRAY_T, p_b JSON_ARRAY_T, p_index PLS_INTEGER) RETURN BOOLEAN IS
			      l_a JSON_OBJECT_T := JSON_OBJECT_T();
			      l_b JSON_OBJECT_T := JSON_OBJECT_T();
			    BEGIN
			      l_a.put('v', p_a.get(p_index));
			      l_b.put('v', p_b.get(p_index));
			      RETURN l_penitent_same_bytes(l_a.get_Blob('v'), l_b.get_Blob('v'));
			    END l_penitent_item_bytes;

			""";

	/** {@code l_penitent_same_member}, its strings told by {@code sameStrings}. */
	private static String member(String sameStrings) {
		return """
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
				        RETURN l_b.is_String AND :same_strings;
				      ELSIF l_a.is_Number THEN
				        RETURN l_b.is_Number AND p_a.get_Number(p_key) = p_b.get_Number(p_key);
				      ELSIF l_a.is_True THEN
				        RETURN l_b.is_True;
				      ELSIF l_a.is_False THEN
				        RETURN l_b.is_False;
				      END IF;
				      RETURN l_a.is_Null AND l_b.is_Null;
				    END l_penitent_same_member;

				""".replace(":same_strings", sameStrings);
	}

	/** {@code l_penitent_same_item}, its strings told by {@code sameStrings}. */
	private static String item(String sameStrings) {
		return """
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
				        RETURN l_b.is_String AND :same_strings;
				      ELSIF l_a.is_Number THEN
				        RETURN l_b.is_Number AND p_a.get_Number(p_index) = p_b.get_Number(p_index);
				      ELSIF l_a.is_True THEN
				        RETURN l_b.is_True;
				      ELSIF l_a.is_False THEN
				        RETURN l_b.is_False;
				      END IF;
				      RETURN l_a.is_Null AND l_b.is_Null;
				    END l_penitent_same_item;

				""".replace(":same_strings", sameStrings);
	}

	private static final String OBJECT_ARRAY_DOCUMENT = """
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
			""";

	/** From 18c on: the strings by {@code get_Clob}. */
	private static final String SAME_DOCUMENT = UTF8 + DECLARED
			+ member("l_penitent_same_text(p_a.get_Clob(p_key), p_b.get_Clob(p_key))")
			+ item("l_penitent_same_text(p_a.get_Clob(p_index), p_b.get_Clob(p_index))")
			+ OBJECT_ARRAY_DOCUMENT;

	/** Before 18c: the strings by their UTF-8 bytes. */
	private static final String SAME_DOCUMENT_BY_BYTES = UTF8 + DECLARED + BY_BYTES
			+ member("l_penitent_same_bytes(p_a.get_Blob(p_key), p_b.get_Blob(p_key))")
			+ item("l_penitent_item_bytes(p_a, p_b, p_index)")
			+ OBJECT_ARRAY_DOCUMENT;
}
