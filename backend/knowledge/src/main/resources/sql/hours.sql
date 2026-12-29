-- 当天休息仍可接续昨日的跨夜时段。明确命中优先于相邻日缺记录。
CREATE OR REPLACE FUNCTION public.regular_open(shop bigint, weekday integer, moment time)
RETURNS boolean LANGUAGE sql STABLE AS $$
WITH days AS (
    SELECT d.today, count(h.id) = 0
            OR (bool_or(h.is_closed) AND bool_or(NOT h.is_closed))
            OR bool_or(NOT h.is_closed AND h.open_time = h.close_time) AS uncertain,
        bool_or(NOT h.is_closed AND CASE WHEN d.today
            THEN moment >= h.open_time AND (moment < h.close_time OR h.close_time < h.open_time)
            ELSE h.close_time < h.open_time AND moment < h.close_time END) AS hit
    FROM (VALUES (true, weekday), (false, (weekday+5)%7+1)) AS d(today, n)
    LEFT JOIN public.business_hour h ON h.restaurant_id=shop AND h.day_of_week=d.n
    GROUP BY d.today
)
SELECT CASE WHEN bool_or(hit AND NOT uncertain) THEN true
            WHEN bool_or(uncertain) THEN NULL ELSE false END FROM days
$$;
