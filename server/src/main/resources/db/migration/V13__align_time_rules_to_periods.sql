-- 已有库升到 V12 后，t_time_rule 仍按时钟窗口保存（常见 08:00–22:00，
-- 签到演示实验室 00:00–24:00）。V11 只给 open_start_period / open_end_period
-- 填了默认值 1 / 10，没有按真实窗口换算，开放时刻和节次对不上。
--
-- 旧数据处理：
-- 1. 还没指定节次方案的实验室挂上当前默认节次表；已经指定的不改。
-- 2. 用该实验室的节次表，找出与 [open_time, close_time) 相交的节，
--    取最小到最大节号，并把 open_time / close_time 改写成这两节的起止时刻。
--    因此 08:00–22:00 和 00:00–24:00 都会落到默认方案的全部节次
--    （东方学院默认表为第 1–13 节，08:30–20:50）。
-- 3. 没有任何节次与旧窗口相交时保留原行，避免把无法识别的窗口改丢。
-- 4. 不更新、不删除预约、占用位图、工位和签到记录。已有预约的开始结束时间保持原样。

UPDATE t_lab AS lab
JOIN (
    SELECT period_set_id
    FROM t_period_set
    WHERE is_default = TRUE
    ORDER BY period_set_id
    LIMIT 1
) AS def
SET lab.period_set_id = def.period_set_id
WHERE lab.period_set_id IS NULL;

UPDATE t_time_rule AS rule
JOIN t_lab AS lab ON lab.lab_id = rule.lab_id
JOIN (
    SELECT rule_id, start_no, end_no
    FROM (
        SELECT rule_inner.rule_id,
               MIN(period.period_no) AS start_no,
               MAX(period.period_no) AS end_no
        FROM t_time_rule AS rule_inner
        JOIN t_lab AS lab_inner ON lab_inner.lab_id = rule_inner.lab_id
        JOIN t_period AS period ON period.period_set_id = lab_inner.period_set_id
        WHERE period.start_time < rule_inner.close_time
          AND period.end_time > rule_inner.open_time
        GROUP BY rule_inner.rule_id
    ) AS overlapped
) AS mapped ON mapped.rule_id = rule.rule_id
JOIN t_period AS start_period
    ON start_period.period_set_id = lab.period_set_id
   AND start_period.period_no = mapped.start_no
JOIN t_period AS end_period
    ON end_period.period_set_id = lab.period_set_id
   AND end_period.period_no = mapped.end_no
SET rule.open_start_period = mapped.start_no,
    rule.open_end_period = mapped.end_no,
    rule.open_time = start_period.start_time,
    rule.close_time = end_period.end_time;
