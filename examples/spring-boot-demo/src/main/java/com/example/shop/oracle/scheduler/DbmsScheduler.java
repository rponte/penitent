package com.example.shop.oracle.scheduler;

import java.time.OffsetDateTime;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;

/**
 * {@code DBMS_SCHEDULER}: a job that runs a PL/SQL block, created, once or on a calendar, run, enabled, disabled,
 * stopped and dropped, and a calendar's next run. {@code CREATE_JOB} has several versions, three of whose first three
 * parameters are texts; by name, {@code JOB_TYPE} and {@code JOB_ACTION} pick the one for a block, and its other
 * parameters keep their {@code DEFAULT}s. Each routine on a job commits, as DDL does; reading a calendar does not.
 *
 * @see <a href=
 *      "https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/DBMS_SCHEDULER.html">
 *      DBMS_SCHEDULER, in Oracle's PL/SQL Packages and Types Reference</a>
 */
@PlsqlPackage(value = "DBMS_SCHEDULER", bind = PlsqlBind.BY_NAME)
public interface DbmsScheduler {

	/** A job of type {@code PLSQL_BLOCK}, enabled or not; it runs when it is enabled, or when it is told to. */
	void createJob(String jobName, String jobType, String jobAction, boolean enabled);

	/**
	 * A recurring job: from {@code startDate}, at each moment the calendar {@code repeatInterval} names, as
	 * {@code FREQ=DAILY;BYHOUR=3}, while it is enabled.
	 */
	void createJob(String jobName, String jobType, String jobAction, OffsetDateTime startDate, String repeatInterval,
			boolean enabled);

	/** The calendar's first moment after {@code returnDateAfter}, counted from {@code startDate}, in its offset. */
	void evaluateCalendarString(String calendarString, OffsetDateTime startDate, OffsetDateTime returnDateAfter,
			PlsqlOut<OffsetDateTime> nextRunDate);

	/** Lets the job run at the moments its calendar names. */
	void enable(String name);

	/** Stops the job from running again; with {@code force}, even while a run of it is under way, which goes on. */
	void disable(String name, boolean force);

	/** Interrupts a run under way in a job process; with {@code force}, kills that process, a privilege apart. */
	void stopJob(String jobName, boolean force);

	/** Runs the job now: in this session, waiting for it, and raising its error, or in a job process of its own. */
	void runJob(String jobName, boolean useCurrentSession);

	void dropJob(String jobName);
}
