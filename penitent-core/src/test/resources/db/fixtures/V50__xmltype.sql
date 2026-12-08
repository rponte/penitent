--
-- XMLTYPE, which Penitent does not carry yet (#122), refused clearly in every place (#386): a routine's parameter and
-- return value, an OBJECT's attribute, a RECORD's field, a collection's element, and a cursor's column.
--

CREATE OR REPLACE TYPE FIXTURE_XML_HOLDER_T AS OBJECT (id NUMBER, doc XMLTYPE);
/

CREATE OR REPLACE TYPE FIXTURE_XML_LIST_T AS TABLE OF XMLTYPE;
/

CREATE OR REPLACE PACKAGE FIXTURE_XMLTYPE AS
	TYPE rec_t IS RECORD (id NUMBER, doc XMLTYPE);
	TYPE index_by_t IS TABLE OF XMLTYPE INDEX BY PLS_INTEGER;
	CURSOR doc_c IS SELECT 1 AS id, XMLTYPE('<a>1</a>') AS doc FROM dual;
	TYPE doc_cursor_t IS REF CURSOR RETURN doc_c%ROWTYPE;
	FUNCTION text_of(p_doc XMLTYPE) RETURN VARCHAR2;
	FUNCTION doc RETURN XMLTYPE;
	PROCEDURE out_doc(p_doc OUT XMLTYPE);
	PROCEDURE in_out_doc(p_doc IN OUT XMLTYPE);
	FUNCTION holder RETURN FIXTURE_XML_HOLDER_T;
	FUNCTION id_of(p_holder FIXTURE_XML_HOLDER_T) RETURN NUMBER;
	FUNCTION rec_of RETURN rec_t;
	FUNCTION list_of RETURN FIXTURE_XML_LIST_T;
	FUNCTION index_by_of RETURN index_by_t;
	FUNCTION docs RETURN SYS_REFCURSOR;
	FUNCTION typed_docs RETURN doc_cursor_t;
	FUNCTION doc_text RETURN CLOB;
	FUNCTION doc_texts RETURN SYS_REFCURSOR;
END FIXTURE_XMLTYPE;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_XMLTYPE AS
	FUNCTION text_of(p_doc XMLTYPE) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_doc.getStringVal();
	END;

	FUNCTION doc RETURN XMLTYPE IS
	BEGIN
		RETURN XMLTYPE('<a>1</a>');
	END;

	PROCEDURE out_doc(p_doc OUT XMLTYPE) IS
	BEGIN
		p_doc := XMLTYPE('<a>1</a>');
	END;

	PROCEDURE in_out_doc(p_doc IN OUT XMLTYPE) IS
	BEGIN
		p_doc := XMLTYPE('<a>2</a>');
	END;

	FUNCTION holder RETURN FIXTURE_XML_HOLDER_T IS
	BEGIN
		RETURN FIXTURE_XML_HOLDER_T(1, XMLTYPE('<a>1</a>'));
	END;

	FUNCTION id_of(p_holder FIXTURE_XML_HOLDER_T) RETURN NUMBER IS
	BEGIN
		RETURN p_holder.id;
	END;

	FUNCTION rec_of RETURN rec_t IS
		r rec_t;
	BEGIN
		r.id := 1;
		r.doc := XMLTYPE('<a>1</a>');
		RETURN r;
	END;

	FUNCTION list_of RETURN FIXTURE_XML_LIST_T IS
	BEGIN
		RETURN FIXTURE_XML_LIST_T(XMLTYPE('<a>1</a>'));
	END;

	FUNCTION index_by_of RETURN index_by_t IS
		l index_by_t;
	BEGIN
		l(1) := XMLTYPE('<a>1</a>');
		RETURN l;
	END;

	FUNCTION docs RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT 1 AS id, XMLTYPE('<a>1</a>') AS doc FROM dual;
		RETURN c;
	END;

	FUNCTION typed_docs RETURN doc_cursor_t IS
		c doc_cursor_t;
	BEGIN
		OPEN c FOR SELECT 1 AS id, XMLTYPE('<a>1</a>') AS doc FROM dual;
		RETURN c;
	END;

	-- the ways out the refusal names: the text of the document, as a CLOB, returned and as a cursor's column
	FUNCTION doc_text RETURN CLOB IS
	BEGIN
		RETURN doc().getClobVal();
	END;

	FUNCTION doc_texts RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT 1 AS id, XMLSERIALIZE(DOCUMENT XMLTYPE('<a>1</a>') AS CLOB) AS doc FROM dual;
		RETURN c;
	END;
END FIXTURE_XMLTYPE;
/
