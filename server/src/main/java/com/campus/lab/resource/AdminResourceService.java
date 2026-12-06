package com.campus.lab.resource;

import com.campus.lab.common.BusinessException;
import com.campus.lab.common.DayTimes;
import com.campus.lab.period.ClassPeriod;
import com.campus.lab.period.PeriodCatalog;
import com.campus.lab.period.PeriodSchedule;
import com.campus.lab.reservation.ResourceStatus;
import com.campus.lab.resource.dto.CreateLabRequest;
import com.campus.lab.resource.dto.CreateTerminalRequest;
import com.campus.lab.resource.dto.CreateTimeRuleRequest;
import com.campus.lab.resource.dto.LabView;
import com.campus.lab.resource.dto.SaveSeatRequest;
import com.campus.lab.resource.dto.SeatView;
import com.campus.lab.resource.dto.TerminalView;
import com.campus.lab.resource.dto.UpdateTimeRuleRequest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminResourceService {

    private static final Set<String> SPEC_LEVELS = Set.of("STANDARD", "HIGH", "GPU");

    private final JdbcTemplate jdbcTemplate;
    private final RuleValidator ruleValidator;
    private final PasswordEncoder passwordEncoder;
    private final PeriodCatalog periodCatalog;

    public AdminResourceService(
            JdbcTemplate jdbcTemplate,
            RuleValidator ruleValidator,
            PasswordEncoder passwordEncoder,
            PeriodCatalog periodCatalog) {
        this.jdbcTemplate = jdbcTemplate;
        this.ruleValidator = ruleValidator;
        this.passwordEncoder = passwordEncoder;
        this.periodCatalog = periodCatalog;
    }

    @Transactional
    public LabView createLab(CreateLabRequest request) {
        PeriodSchedule schedule = periodCatalog.defaultSchedule();
        int openEnd = Math.min(TimeRule.defaultOpenEnd(), schedule.slotCount());
        ClassPeriod first = schedule.periodAt(TimeRule.defaultOpenStart() - 1);
        ClassPeriod last = schedule.periodAt(openEnd - 1);
        try {
            jdbcTemplate.update("""
                    INSERT INTO t_lab (lab_code, name, location, capacity, status, period_set_id)
                    VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                    """, request.code(), request.name(), request.location(), request.capacity(),
                    schedule.periodSetId());
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT, "实验室编码已存在");
        }
        LabView created = labByCode(request.code());
        for (int day = 1; day <= 7; day++) {
            jdbcTemplate.update("""
                    INSERT INTO t_time_rule
                        (lab_id, day_of_week, open_time, close_time,
                         open_start_period, open_end_period)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, created.labId(), day,
                    DayTimes.format(first.start(), false), DayTimes.format(last.end(), true),
                    TimeRule.defaultOpenStart(), openEnd);
        }
        return created;
    }

    @Transactional
    public LabView updateLabStatus(long labId, ResourceStatus status) {
        requireLab(labId);
        jdbcTemplate.update("UPDATE t_lab SET status = ? WHERE lab_id = ?", status.name(), labId);
        return requireLab(labId);
    }

    @Transactional
    public SeatView updateSeatStatus(long seatId, ResourceStatus status, Authentication authentication) {
        SeatView seat = requireSeat(seatId);
        requireLabManager(seat.labId(), authentication);
        jdbcTemplate.update(
                "UPDATE t_lab_seat SET seat_status = ? WHERE seat_id = ?", status.name(), seatId);
        return requireSeat(seatId);
    }

    @Transactional
    public SeatView createSeat(long labId, SaveSeatRequest request, Authentication authentication) {
        requireLabManager(labId, authentication);
        validateSeat(request);
        try {
            jdbcTemplate.update("""
                    INSERT INTO t_lab_seat
                        (lab_id, seat_code, zone_code, seat_index, spec_level, near_window, seat_status)
                    VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
                    """, labId, request.seatCode().trim(), request.zoneCode().trim(),
                    request.seatIndex(), request.specLevel().trim(), request.nearWindow());
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT, "工位编码或序号已存在");
        }
        return seatByCode(labId, request.seatCode().trim());
    }

    @Transactional
    public SeatView updateSeat(
            long labId, long seatId, SaveSeatRequest request, Authentication authentication) {
        requireLabManager(labId, authentication);
        SeatView existing = requireSeat(seatId);
        if (existing.labId() != labId) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "工位不存在");
        }
        validateSeat(request);
        try {
            jdbcTemplate.update("""
                    UPDATE t_lab_seat
                    SET seat_code = ?, zone_code = ?, seat_index = ?, spec_level = ?, near_window = ?
                    WHERE seat_id = ? AND lab_id = ?
                    """, request.seatCode().trim(), request.zoneCode().trim(), request.seatIndex(),
                    request.specLevel().trim(), request.nearWindow(), seatId, labId);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT, "工位编码或序号已存在");
        }
        return requireSeat(seatId);
    }

    @Transactional
    public void deleteSeat(long labId, long seatId, Authentication authentication) {
        requireLabManager(labId, authentication);
        SeatView seat = requireSeat(seatId);
        if (seat.labId() != labId) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "工位不存在");
        }
        Integer used = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_reservation_seat WHERE seat_id = ?", Integer.class, seatId);
        if (used != null && used > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "工位已有预约，不能删除");
        }
        jdbcTemplate.update("DELETE FROM t_seat_bitmap WHERE seat_id = ?", seatId);
        jdbcTemplate.update("DELETE FROM t_lab_seat WHERE seat_id = ? AND lab_id = ?", seatId, labId);
    }

    @Transactional
    public com.campus.lab.resource.dto.TimeRuleView createRule(
            long labId, CreateTimeRuleRequest request, Authentication authentication) {
        requireLabManager(labId, authentication);
        try {
            jdbcTemplate.update("""
                    INSERT INTO t_time_rule
                        (lab_id, day_of_week, open_time, close_time,
                         open_start_period, open_end_period, min_periods, max_periods,
                         advance_min_days, advance_max_days)
                    VALUES (?, ?, '08:30:00', '09:15:00', 1, 1, ?, ?, ?, ?)
                    """, labId, request.dayOfWeek(), request.minPeriods(), request.maxPeriods(),
                    request.advanceMinDays(), request.advanceMaxDays());
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT, "该星期已有开放规则");
        }
        Long ruleId = jdbcTemplate.queryForObject(
                "SELECT rule_id FROM t_time_rule WHERE lab_id = ? AND day_of_week = ?",
                Long.class, labId, request.dayOfWeek());
        return updateRule(labId, ruleId, new UpdateTimeRuleRequest(
                request.openStartPeriod(), request.openEndPeriod(),
                request.minPeriods(), request.maxPeriods(),
                request.advanceMinDays(), request.advanceMaxDays()), authentication);
    }

    @Transactional
    public void deleteRule(long labId, long ruleId, Authentication authentication) {
        requireLabManager(labId, authentication);
        requireRule(labId, ruleId);
        jdbcTemplate.update("DELETE FROM t_time_rule WHERE lab_id = ? AND rule_id = ?", labId, ruleId);
    }

    @Transactional
    public com.campus.lab.resource.dto.TimeRuleView updateRule(
            long labId, long ruleId, UpdateTimeRuleRequest request, Authentication authentication) {
        requireLabManager(labId, authentication);
        TimeRule existing = requireRule(labId, ruleId);
        PeriodSchedule schedule = periodCatalog.forLab(labId);
        if (request.openEndPeriod() > schedule.slotCount()
                || request.openEndPeriod() < request.openStartPeriod()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "开放节次范围无效");
        }
        ClassPeriod first = schedule.periodAt(request.openStartPeriod() - 1);
        ClassPeriod last = schedule.periodAt(request.openEndPeriod() - 1);
        java.time.LocalTime openTime = first.start();
        java.time.LocalTime closeTime = last.end();
        TimeRule candidate = new TimeRule(
                existing.ruleId(), existing.labId(), existing.dayOfWeek(), openTime, closeTime,
                request.openStartPeriod(), request.openEndPeriod(),
                request.minPeriods(), request.maxPeriods(),
                request.advanceMinDays(), request.advanceMaxDays());
        ReservationRuleConfig global;
        EffectiveTimeRule effective;
        try {
            global = loadReservationRuleConfig();
            effective = ruleValidator.merge(candidate, global);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
        if (effective.advanceMinDays() > effective.advanceMaxDays()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "最少提前天数不能大于最多提前天数");
        }
        jdbcTemplate.update("""
                UPDATE t_time_rule
                SET open_time = ?, close_time = ?, open_start_period = ?, open_end_period = ?,
                    min_periods = ?, max_periods = ?, advance_min_days = ?, advance_max_days = ?
                WHERE rule_id = ? AND lab_id = ?
                """, DayTimes.format(openTime, false), DayTimes.format(closeTime, true),
                request.openStartPeriod(), request.openEndPeriod(),
                request.minPeriods(), request.maxPeriods(),
                request.advanceMinDays(), request.advanceMaxDays(), ruleId, labId);
        return com.campus.lab.resource.dto.TimeRuleView.from(
                ruleValidator.merge(requireRule(labId, ruleId), global));
    }

    @Transactional
    public TerminalView createTerminal(CreateTerminalRequest request) {
        int secretByteLength = request.initialSecret()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if (secretByteLength > 72) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "终端初始秘密不能超过72个UTF-8字节");
        }
        requireLab(request.labId());
        String secretHash = passwordEncoder.encode(request.initialSecret());
        try {
            jdbcTemplate.update("""
                    INSERT INTO t_device
                        (lab_id, device_type, device_name, model, status,
                         terminal_code, terminal_secret_hash)
                    VALUES (?, 'CHECKIN_TERMINAL', ?, ?, 'ACTIVE', ?, ?)
                    """, request.labId(), request.deviceName(), request.model(),
                    request.terminalCode(), secretHash);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT, "终端编码已存在");
        }
        return terminalByCode(request.terminalCode());
    }

    public void requireLabManager(long labId, Authentication authentication) {
        requireLab(labId);
        if (authentication == null || !hasRole(authentication, "ROLE_SYS_ADMIN")) {
            if (authentication == null || !hasRole(authentication, "ROLE_LAB_ADMIN")) {
                throw new BusinessException(HttpStatus.FORBIDDEN, "没有管理该实验室的权限");
            }
            long userId;
            try {
                userId = Long.parseLong(authentication.getName());
            } catch (NumberFormatException exception) {
                throw new BusinessException(HttpStatus.FORBIDDEN, "没有管理该实验室的权限");
            }
            Integer assigned = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM t_lab_admin WHERE lab_id = ? AND user_id = ?",
                    Integer.class, labId, userId);
            if (assigned == null || assigned == 0) {
                throw new BusinessException(HttpStatus.FORBIDDEN, "没有管理该实验室的权限");
            }
        }
    }

    private static boolean hasRole(Authentication authentication, String role) {
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if (role.equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    private static void validateSeat(SaveSeatRequest request) {
        if (!SPEC_LEVELS.contains(request.specLevel().trim())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "配置等级必须是 STANDARD、HIGH 或 GPU");
        }
    }

    private SeatView seatByCode(long labId, String seatCode) {
        List<SeatView> seats = jdbcTemplate.query("""
                SELECT seat_id, lab_id, seat_code, zone_code, seat_index,
                       spec_level, near_window, seat_status
                FROM t_lab_seat WHERE lab_id = ? AND seat_code = ?
                """, (rs, rowNum) -> mapSeat(rs), labId, seatCode);
        if (seats.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "工位不存在");
        }
        return seats.getFirst();
    }

    private LabView requireLab(long labId) {
        List<LabView> labs = jdbcTemplate.query("""
                SELECT lab_id, lab_code, name, location, capacity, status
                FROM t_lab WHERE lab_id = ?
                """, (rs, rowNum) -> mapLab(rs), labId);
        if (labs.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "实验室不存在");
        }
        return labs.getFirst();
    }

    private LabView labByCode(String code) {
        return jdbcTemplate.queryForObject("""
                SELECT lab_id, lab_code, name, location, capacity, status
                FROM t_lab WHERE lab_code = ?
                """, (rs, rowNum) -> mapLab(rs), code);
    }

    private LabView mapLab(ResultSet rs) throws SQLException {
        return new LabView(
                rs.getLong("lab_id"), rs.getString("lab_code"), rs.getString("name"),
                rs.getString("location"), rs.getInt("capacity"),
                ResourceStatus.valueOf(rs.getString("status")));
    }

    private SeatView requireSeat(long seatId) {
        List<SeatView> seats = jdbcTemplate.query("""
                SELECT seat_id, lab_id, seat_code, zone_code, seat_index,
                       spec_level, near_window, seat_status
                FROM t_lab_seat WHERE seat_id = ?
                """, (rs, rowNum) -> mapSeat(rs), seatId);
        if (seats.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "工位不存在");
        }
        return seats.getFirst();
    }

    private static SeatView mapSeat(ResultSet rs) throws SQLException {
        return new SeatView(
                rs.getLong("seat_id"), rs.getLong("lab_id"), rs.getString("seat_code"),
                rs.getString("zone_code"), rs.getInt("seat_index"), rs.getString("spec_level"),
                rs.getBoolean("near_window"), ResourceStatus.valueOf(rs.getString("seat_status")));
    }

    private TimeRule requireRule(long labId, long ruleId) {
        List<TimeRule> rules = jdbcTemplate.query("""
                SELECT rule_id, lab_id, day_of_week, open_time, close_time,
                       open_start_period, open_end_period, min_periods, max_periods,
                       advance_min_days, advance_max_days
                FROM t_time_rule WHERE lab_id = ? AND rule_id = ?
                """, (rs, rowNum) -> new TimeRule(
                rs.getLong("rule_id"), rs.getLong("lab_id"), rs.getInt("day_of_week"),
                DayTimes.parseDatabaseTime(rs.getString("open_time")),
                DayTimes.parseDatabaseTime(rs.getString("close_time")),
                rs.getInt("open_start_period"), rs.getInt("open_end_period"),
                rs.getObject("min_periods", Integer.class),
                rs.getObject("max_periods", Integer.class),
                rs.getObject("advance_min_days", Integer.class),
                rs.getObject("advance_max_days", Integer.class)), labId, ruleId);
        if (rules.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "实验室时间规则不存在");
        }
        return rules.getFirst();
    }

    private TerminalView terminalByCode(String terminalCode) {
        return jdbcTemplate.queryForObject("""
                SELECT device_id, lab_id, device_name, model, terminal_code, status
                FROM t_device WHERE terminal_code = ? AND device_type = 'CHECKIN_TERMINAL'
                """, (rs, rowNum) -> new TerminalView(
                rs.getLong("device_id"), rs.getLong("lab_id"), rs.getString("device_name"),
                rs.getString("model"), rs.getString("terminal_code"),
                ResourceStatus.valueOf(rs.getString("status"))), terminalCode);
    }

    private ReservationRuleConfig loadReservationRuleConfig() {
        Map<String, String> config = jdbcTemplate.query("""
                SELECT config_key, config_value FROM t_sys_config
                WHERE config_key IN (
                    'reservation.duration.min.periods',
                    'reservation.duration.max.periods',
                    'reservation.advance.min.days',
                    'reservation.advance.max.days')
                """, rs -> {
            Map<String, String> values = new HashMap<>();
            while (rs.next()) {
                values.put(rs.getString(1), rs.getString(2));
            }
            return values;
        });
        return new ReservationRuleConfig(
                requiredInt(config, "reservation.duration.min.periods"),
                requiredInt(config, "reservation.duration.max.periods"),
                requiredInt(config, "reservation.advance.min.days"),
                requiredInt(config, "reservation.advance.max.days"));
    }

    private int requiredInt(Map<String, String> config, String key) {
        String value = config.get(key);
        if (value == null) {
            throw new IllegalStateException("缺少预约规则配置: " + key);
        }
        return Integer.parseInt(value);
    }
}
