package com.example.shop.coordination;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_SCHEDULER}: a job that runs a PL/SQL block, created, run and dropped. {@code CREATE_JOB} has several
 * versions, three of whose first three parameters are texts; by name, {@code JOB_TYPE} and {@code JOB_ACTION} pick the
 * one for a block, and its other parameters keep their {@code DEFAULT}s. Each of these routines commits, as DDL does.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_SCHEDULER.html">
 *      DBMS_SCHEDULER, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage(value = "DBMS_SCHEDULER", bind = PlsqlBind.BY_NAME)
public interface DbmsScheduler {

	/** A job of type {@code PLSQL_BLOCK}, enabled or not; it runs when it is enabled, or when it is told to. */
	void createJob(String jobName, String jobType, String jobAction, boolean enabled);

	/** Runs the job now: in this session, waiting for it, and raising its error, or in a job process of its own. */
	void runJob(String jobName, boolean useCurrentSession);

	void dropJob(String jobName);
}
