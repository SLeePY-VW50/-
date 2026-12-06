package com.campus.lab;

import org.springframework.jdbc.core.JdbcTemplate;

/** Removes committed rows left by earlier runs so tests can start from the demo seed. */
final class TestDataReset {

    private TestDataReset() {
    }

    static void operationalRows(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM t_timetable_attendance");
        jdbc.update("DELETE FROM t_timetable_session");
        jdbc.update("DELETE FROM t_timetable_roster");
        jdbc.update("DELETE FROM t_timetable_entry");
        jdbc.update("DELETE FROM t_semester WHERE code <> '2026-2027-1'");
        jdbc.update("DELETE FROM t_algorithm_experiment");
        jdbc.update("DELETE FROM t_schedule_result");
        jdbc.update("DELETE FROM t_schedule_task");
        jdbc.update("DELETE FROM t_stat_daily");
        jdbc.update("DELETE FROM t_appeal");
        jdbc.update("DELETE FROM t_credit_record");
        jdbc.update("DELETE FROM t_violation");
        jdbc.update("DELETE FROM t_reservation_log");
        jdbc.update("DELETE FROM t_reservation_seat");
        jdbc.update("DELETE FROM t_reservation");
        jdbc.update("DELETE FROM t_reservation_batch");
        jdbc.update("DELETE FROM t_seat_bitmap");
        jdbc.update("DELETE FROM t_slot_bitmap");
        jdbc.update("""
                DELETE FROM t_device
                WHERE terminal_code IS NULL OR terminal_code <> 'LAB-A-TERM'
                """);
        jdbc.update("""
                DELETE a FROM t_lab_admin a
                JOIN t_lab l ON l.lab_id = a.lab_id
                WHERE l.lab_code NOT IN ('LAB-A', 'LAB-B', 'LAB-CHECKIN-DEMO')
                """);
        jdbc.update("""
                DELETE s FROM t_lab_seat s
                JOIN t_lab l ON l.lab_id = s.lab_id
                WHERE l.lab_code NOT IN ('LAB-A', 'LAB-B', 'LAB-CHECKIN-DEMO')
                """);
        jdbc.update("""
                DELETE r FROM t_time_rule r
                JOIN t_lab l ON l.lab_id = r.lab_id
                WHERE l.lab_code NOT IN ('LAB-A', 'LAB-B', 'LAB-CHECKIN-DEMO')
                """);
        jdbc.update("""
                DELETE FROM t_lab
                WHERE lab_code NOT IN ('LAB-A', 'LAB-B', 'LAB-CHECKIN-DEMO')
                """);
        jdbc.update("""
                DELETE ur FROM sys_user_role ur
                JOIN sys_user u ON u.user_id = ur.user_id
                WHERE u.account NOT IN ('20240001', 'T1001', 'L1001', 'A1001')
                """);
        jdbc.update("""
                DELETE FROM t_lab_admin
                WHERE user_id NOT IN (
                    SELECT user_id FROM sys_user
                    WHERE account IN ('20240001', 'T1001', 'L1001', 'A1001')
                )
                """);
        jdbc.update("""
                DELETE FROM sys_user
                WHERE account NOT IN ('20240001', 'T1001', 'L1001', 'A1001')
                """);
        jdbc.update("""
                UPDATE sys_user SET status = 'ACTIVE', credit_score = 100
                WHERE account IN ('20240001', 'T1001', 'L1001', 'A1001')
                """);
    }
}
