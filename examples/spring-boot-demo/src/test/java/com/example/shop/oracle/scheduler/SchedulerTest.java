package com.example.shop.oracle.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.shop.DemoTest;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * Example 8, {@code DBMS_SCHEDULER}: a job that runs a PL/SQL block, created, once or on a calendar, run in this
 * session or in a job process of its own, enabled, disabled, stopped and dropped, its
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

	@Test
	@DisplayName("a calendar's next run after a moment, in the moment's offset: no job, nothing committed")
	void the_next_run() {
		// arrange
		OffsetDateTime morning = OffsetDateTime.of(2026, 12, 3, 10, 0, 0, 0, ZoneOffset.ofHours(-3));
		PlsqlOut<OffsetDateTime> next = new PlsqlOut<>();

		// act
		scheduler.evaluateCalendarString("FREQ=DAILY;BYHOUR=3;BYMINUTE=0;BYSECOND=0", morning, morning, next);

		// assert
		assertThat(next.get()).isEqualTo(OffsetDateTime.of(2026, 12, 4, 3, 0, 0, 0, ZoneOffset.ofHours(-3)));
	}

	@Test
	@DisplayName("a calendar Oracle cannot read: the scheduler's own error, by its code")
	void a_calendar_that_is_wrong() {
		// arrange
		OffsetDateTime now = OffsetDateTime.now();

		// act, assert
		assertThatThrownBy(() -> scheduler.evaluateCalendarString("FREQ=FORTNIGHTLY", now, now, new PlsqlOut<>()))
				.isInstanceOfSatisfying(PlsqlExecutionException.class, e -> assertThat(e.getCode()).isEqualTo(27412));
	}

	@Test
	@DisplayName("a recurring job created disabled: it runs once enabled, every second, and no more once disabled")
	void a_recurring_job() throws InterruptedException {
		// arrange
		scheduler.createJob("EVERY_SECOND_REPORT", "PLSQL_BLOCK", REPORT, OffsetDateTime.now(), "FREQ=SECONDLY;INTERVAL=1",
				false);

		// act
		scheduler.enable("EVERY_SECOND_REPORT");
		boolean ranTwice = waitUntil(() -> reports() >= 2, Duration.ofSeconds(30));
		scheduler.disable("EVERY_SECOND_REPORT", true);
		waitUntil(() -> false, Duration.ofSeconds(1));
		int whenDisabled = reports();
		waitUntil(() -> false, Duration.ofSeconds(3));

		// assert
		assertThat(ranTwice).isTrue();
		assertThat(reports()).isEqualTo(whenDisabled);
		assertThat(jdbc.queryForObject("SELECT enabled FROM user_scheduler_jobs WHERE job_name = 'EVERY_SECOND_REPORT'",
				String.class)).isEqualTo("FALSE");
	}

	@Test
	@DisplayName("a job running apart, stopped: its block is interrupted, and its run is logged STOPPED")
	void a_job_stopped() throws InterruptedException {
		// arrange
		scheduler.createJob("ENDLESS_REPORT", "PLSQL_BLOCK", "begin dbms_session.sleep(60); end;", false);
		scheduler.runJob("ENDLESS_REPORT", false);
		boolean running = waitUntil(() -> jdbc.queryForObject(
				"SELECT COUNT(*) FROM user_scheduler_running_jobs WHERE job_name = 'ENDLESS_REPORT'", Integer.class) == 1,
				Duration.ofSeconds(30));

		// act
		scheduler.stopJob("ENDLESS_REPORT", false);

		// assert
		assertThat(running).isTrue();
		assertThat(statusOf("ENDLESS_REPORT", Duration.ofSeconds(30))).isEqualTo("STOPPED");
	}

	/** The job's run, once its process has logged it, waiting up to {@code limit}: a run apart is not waited for. */
	private String statusOf(String job, Duration limit) throws InterruptedException {
		String sql = "SELECT status FROM user_scheduler_job_run_details WHERE job_name = ?";
		waitUntil(() -> !jdbc.queryForList(sql, String.class, job).isEmpty(), limit);
		List<String> status = jdbc.queryForList(sql, String.class, job);
		return status.isEmpty() ? null : status.get(0);
	}

	/** Whether {@code condition} came true within {@code limit}, asked every 200 ms. */
	private static boolean waitUntil(BooleanSupplier condition, Duration limit) throws InterruptedException {
		long deadline = System.nanoTime() + limit.toNanos();
		while (System.nanoTime() < deadline) {
			if (condition.getAsBoolean()) {
				return true;
			}
			Thread.sleep(200);
		}
		return false;
	}

	private int reports() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM stock_reports", Integer.class);
	}
}
