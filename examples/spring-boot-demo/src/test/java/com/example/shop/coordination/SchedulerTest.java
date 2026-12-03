package com.example.shop.coordination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 8, {@code DBMS_SCHEDULER}: a job that runs a PL/SQL block, created, run in this session or in a job process of its own, and dropped, its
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
	@DisplayName("a job run in a job process of its own: the call returns at once, and the block runs and commits apart")
	void a_job_run_apart() throws InterruptedException {
		// arrange
		scheduler.createJob("SLOW_REPORT", "PLSQL_BLOCK", REPORT.replace("begin", "begin dbms_session.sleep(2);"), false);

		// act
		long started = System.nanoTime();
		scheduler.runJob("SLOW_REPORT", false);
		Duration call = Duration.ofNanos(System.nanoTime() - started);

		// assert
		assertThat(call).isLessThan(Duration.ofSeconds(2));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stock_reports", Integer.class)).isZero();
		assertThat(statusOf("SLOW_REPORT", Duration.ofSeconds(30))).isEqualTo("SUCCEEDED");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stock_reports", Integer.class)).isEqualTo(1);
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

	/** The job's run, once its process has logged it, waiting up to {@code limit}: a run apart is not waited for. */
	private String statusOf(String job, Duration limit) throws InterruptedException {
		long deadline = System.nanoTime() + limit.toNanos();
		while (System.nanoTime() < deadline) {
			List<String> status = jdbc.queryForList(
					"SELECT status FROM user_scheduler_job_run_details WHERE job_name = ?", String.class, job);
			if (!status.isEmpty()) {
				return status.get(0);
			}
			Thread.sleep(200);
		}
		return null;
	}
}
