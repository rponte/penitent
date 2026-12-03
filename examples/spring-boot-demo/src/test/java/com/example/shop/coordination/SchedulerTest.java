package com.example.shop.coordination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 8, {@code DBMS_SCHEDULER}: a job that runs a PL/SQL block, created, run in this session and dropped, its
 * outcome read back from {@code USER_SCHEDULER_JOB_RUN_DETAILS}. Not {@code @Transactional}: the scheduler commits,
 * as DDL does; what a test leaves, it deletes at its end, but the jobs' log, which only {@code MANAGE SCHEDULER}
 * purges: each test names its own job.
 */
@DemoTest
@DisplayName("DBMS_SCHEDULER: a job running a PL/SQL block, created, run and dropped")
class SchedulerTest {

	static final String REPORT = """
			begin
			  insert into stock_reports (products, units) select count(*), nvl(sum(stock), 0) from products;
			end;""";

	@Autowired DbmsScheduler scheduler;
	@Autowired JdbcTemplate jdbc;

	@AfterEach
	void drop_what_is_left() {
		jdbc.update("DELETE FROM stock_reports");
		for (String job : jdbc.queryForList("SELECT job_name FROM user_scheduler_jobs", String.class)) {
			scheduler.dropJob(job);
		}
	}

	@Test
	@DisplayName("a job created disabled and run in this session: its block has run when the call returns")
	void a_job_run_now() {
		// arrange
		scheduler.createJob("STOCK_REPORT", "PLSQL_BLOCK", REPORT, false);

		// act
		scheduler.runJob("STOCK_REPORT", true);

		// assert
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stock_reports", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT status FROM user_scheduler_job_run_details WHERE job_name = 'STOCK_REPORT'",
				String.class)).isEqualTo("SUCCEEDED");
	}

	@Test
	@DisplayName("a job whose block fails: run in this session, its error is the routine's, with the block's code")
	void a_job_that_fails() {
		// arrange
		scheduler.createJob("BROKEN_REPORT", "PLSQL_BLOCK",
				"begin raise_application_error(-20301, 'the report has no products'); end;", false);

		// act, assert
		assertThatThrownBy(() -> scheduler.runJob("BROKEN_REPORT", true))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20301));
		assertThat(jdbc.queryForObject("SELECT status FROM user_scheduler_job_run_details WHERE job_name = 'BROKEN_REPORT'",
				String.class)).isEqualTo("FAILED");
	}
}
