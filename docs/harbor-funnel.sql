-- MariaDB 11.4. Read-only, rolling 30-day first-join cohort.
-- Use a reporting replica. Requires player_log.session and module event logging.
-- Missing or expired events cannot be distinguished from an unreached milestone.
-- Counts are per unique player, never per login. Times include offline periods.
-- "Failed" includes all FAILED outcomes, not exclusively whole-party deaths.
-- First subsequent start of the same boss in that season counts as a retry.
-- No chat, command, mail body, or identifiable fields appear in the results.
WITH cohort AS (
    SELECT uuid, first_join FROM players
    WHERE first_join >= CURRENT_TIMESTAMP - INTERVAL 30 DAY
), activity AS (
    SELECT l.uuid,
           MIN(CASE WHEN l.action='session.join' THEN l.created_at END) AS sailed,
           MIN(CASE WHEN l.action='fishing.caught' THEN l.created_at END) AS caught,
           MIN(CASE WHEN l.action='economy.fish_sold' THEN l.created_at END) AS sold
    FROM player_log l JOIN cohort c ON c.uuid=l.uuid
    WHERE l.server='play' AND l.created_at>=c.first_join
      AND l.created_at>=CURRENT_TIMESTAMP - INTERVAL 30 DAY
      AND l.action IN ('session.join','fishing.caught','economy.fish_sold')
    GROUP BY l.uuid
), region_visits AS (
    SELECT f.uuid, MIN(f.set_at) AS visited
    FROM player_flags f JOIN cohort c ON c.uuid=f.uuid
    WHERE f.flag LIKE 'visited/%' AND f.flag <> 'visited/harbor'
      AND f.set_at>=c.first_join
    GROUP BY f.uuid
), attempts AS (
    SELECT p.uuid,b.boss_id,b.season,b.started_at,b.ended_at,b.state,
           LEAD(b.started_at) OVER(PARTITION BY p.uuid,b.boss_id,b.season ORDER BY b.started_at,b.encounter_id) AS next_start
    FROM boss_participation p JOIN boss_encounter b ON b.encounter_id=p.encounter_id
    JOIN cohort c ON c.uuid=p.uuid
    WHERE b.started_at>=c.first_join AND b.state IN ('CLEARED','FAILED','RUNNING')
), failures AS (
    SELECT *,ROW_NUMBER() OVER(PARTITION BY uuid ORDER BY ended_at,boss_id) AS seq
    FROM attempts WHERE state='FAILED' AND ended_at IS NOT NULL
), milestones AS (
    SELECT c.first_join,a.sailed,a.caught,a.sold,r.visited,f.ended_at AS failed,f.next_start AS retried
    FROM cohort c LEFT JOIN activity a ON c.uuid=a.uuid
    LEFT JOIN region_visits r ON c.uuid=r.uuid
    LEFT JOIN failures f ON c.uuid=f.uuid AND f.seq=1
), durations AS (
    SELECT '01 first arrival on Play' AS stage,TIMESTAMPDIFF(SECOND,first_join,sailed) AS seconds_elapsed FROM milestones
    UNION ALL SELECT '02 first catch',TIMESTAMPDIFF(SECOND,first_join,caught) FROM milestones
    UNION ALL SELECT '03 first sale',TIMESTAMPDIFF(SECOND,first_join,sold) FROM milestones
    UNION ALL SELECT '04 first non-harbor region',TIMESTAMPDIFF(SECOND,first_join,visited) FROM milestones
    UNION ALL SELECT '05 first boss failure',TIMESTAMPDIFF(SECOND,first_join,failed) FROM milestones
    UNION ALL SELECT '06 retry after failure',TIMESTAMPDIFF(SECOND,failed,retried) FROM milestones WHERE failed IS NOT NULL
), summary AS (
    SELECT stage,seconds_elapsed,MEDIAN(seconds_elapsed) OVER(PARTITION BY stage) AS median_seconds
    FROM durations
)
SELECT stage,COUNT(*) AS eligible,COUNT(seconds_elapsed) AS reached,
       ROUND(100*COUNT(seconds_elapsed)/COUNT(*),1) AS reached_pct,
       CASE WHEN COUNT(seconds_elapsed)>=5 THEN MAX(median_seconds) END AS median_seconds
FROM summary GROUP BY stage ORDER BY stage;
