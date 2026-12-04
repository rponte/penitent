package com.example.shop.oracle;

import java.util.List;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;

/**
 * {@code DBMS_OUTPUT}: what a routine writes with {@code PUT_LINE} waits in a buffer that is the session's, so it is
 * read back on the same connection, inside one transaction. {@code ENABLE}, {@code PUT_LINE}, {@code GET_LINE} and
 * {@code GET_LINES} are mapped as any package's routines; {@link #getLines()}, a {@code default} method, reads the
 * whole buffer through {@code GET_LINES}, and {@link #putLines}, a block, writes many lines in one call, as the
 * package has no routine for it.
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
	 * Up to {@code numlines} lines in one call, and in {@code numlines} how many came. {@code GET_LINES} has two
	 * versions, for a PL/SQL table and for {@code DBMSOUTPUT_LINESARRAY}, which a {@code List<String>} fits alike:
	 * {@code @PlsqlType} names the second.
	 */
	@PlsqlRoutine("GET_LINES")
	void getLines(@PlsqlType("DBMSOUTPUT_LINESARRAY") PlsqlOut<List<String>> lines, PlsqlOut<Integer> numlines);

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

	/** All the lines in the buffer, emptying it: {@link #getLines(PlsqlOut, PlsqlOut)} asked for as many as there are. */
	default List<String> getLines() {
		PlsqlOut<List<String>> lines = new PlsqlOut<>();
		PlsqlOut<Integer> count = PlsqlOut.of(Integer.MAX_VALUE);
		getLines(lines, count);
		return lines.get().subList(0, count.get());
	}
}
