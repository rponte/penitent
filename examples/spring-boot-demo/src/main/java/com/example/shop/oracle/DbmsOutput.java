package com.example.shop.oracle;

import java.util.List;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlType;

/**
 * {@code DBMS_OUTPUT}: what a routine writes with {@code PUT_LINE} waits in a buffer that is the session's, so it is
 * read back on the same connection, inside one transaction. {@code ENABLE}, {@code PUT_LINE} and {@code GET_LINE} are
 * mapped as any package's routines, a call per line; {@link #putLines} and {@link #getLines}, blocks in the same
 * interface, take or bring back all the lines in one call.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_OUTPUT.html">
 *      DBMS_OUTPUT, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage("DBMS_OUTPUT")
public interface DbmsOutput {

	/** {@code null} for a buffer with no limit. */
	void enable(Integer bufferSize);

	/** Writes nothing until {@link #enable} is called on the session. */
	void putLine(String line);

	/** Two {@code OUT}s: the line, and a status, 0 for a line and 1 when the buffer is empty. */
	void getLine(PlsqlOut<String> line, PlsqlOut<Integer> status);

	/**
	 * Enables the buffer and writes each line, in one call. A block, since {@code DBMS_OUTPUT} has no routine that
	 * takes many lines: they come as {@code DBMSOUTPUT_LINESARRAY}, the collection {@code GET_LINES} uses, which
	 * {@code @PlsqlType} names, as a block's parameter has no type in the dictionary.
	 */
	@PlsqlBlock("""
			declare
			  l_lines dbmsoutput_linesarray := :lines;
			begin
			  dbms_output.enable(null);
			  for i in 1 .. l_lines.count loop
			    dbms_output.put_line(l_lines(i));
			  end loop;
			end;""")
	void putLines(@PlsqlType("DBMSOUTPUT_LINESARRAY") List<String> lines);

	/**
	 * The buffer's lines, all of them, emptying it; an empty list when it has none. A block, since {@code GET_LINES} has
	 * two versions that differ only in the collection, a PL/SQL table or {@code DBMSOUTPUT_LINESARRAY}, which a
	 * {@code List<String>} does not tell apart: the block calls the second. The array comes back longer than what it
	 * holds, so it is trimmed to the count {@code GET_LINES} answers.
	 */
	@PlsqlBlock(value = """
			declare
			  l_lines dbmsoutput_linesarray;
			  l_count integer := 2147483647;
			begin
			  dbms_output.get_lines(l_lines, l_count);
			  l_lines.trim(l_lines.count - l_count);
			  :result := l_lines;
			end;""", resultType = "DBMSOUTPUT_LINESARRAY")
	List<String> getLines();
}
