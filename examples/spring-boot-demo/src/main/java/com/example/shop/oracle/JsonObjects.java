package com.example.shop.oracle;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * {@code JSON_OBJECT_T}, through an anonymous block: it is an object type, but not one to map as a Java record. Its
 * only attributes are {@code DOM}, a handle to a document that lives in the session's memory, and a {@code DUMMY}; all
 * it offers is in its member methods, {@code PARSE}, {@code PUT} and {@code TO_STRING}, which only PL/SQL calls. The
 * block does the work there. The document comes and goes as a {@link PlsqlJson}, which in a block is Oracle's
 * {@code JSON} type, so the block neither parses nor writes text: {@code JSON_OBJECT_T} is built from it, and
 * {@code TO_JSON} hands it back. A {@code Map} would be refused before the call, as a block cannot tell whether it is
 * JSON or text.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/json-types.html#GUID-10062646-E36F-48B1-9F24-751B613DFB5A">
 *      JSON_OBJECT_T, in Oracle's PL/SQL Packages and Types Reference</a>
 */
public interface JsonObjects {

	/** The document with {@code key} set to {@code value}. */
	@PlsqlBlock("""
			declare
			  l_object json_object_t := json_object_t(:document);
			begin
			  l_object.put(:key, :value);
			  :result := l_object.to_json;
			end;""")
	PlsqlJson withKey(PlsqlJson document, String key, String value);
}
