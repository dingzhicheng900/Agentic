-- 仅用于隔离的演示库。重置八张业务表，固定日期便于复测。
TRUNCATE review, business_hour, dish, restaurant_facility, restaurant_location,
    restaurant_spec, restaurant, brand RESTART IDENTITY;
INSERT INTO brand(name, description, metadata)
SELECT n, n || '模拟连锁餐厅', '{"风格":"家常","连锁":true,"年份":1998}'
FROM unnest(ARRAY['禾记','青禾','粤庭','海底捞','川巷','山城','樱木','海风']) n;

INSERT INTO restaurant(id,brand_id,name,cuisine,status,description,address,metadata,is_deleted)
SELECT i,b.id, CASE i WHEN 101 THEN '禾记广场店' WHEN 102 THEN '禾记西街店'
    WHEN 103 THEN '青禾东路店' WHEN 104 THEN '粤庭南路店' ELSE b.name||i||'店' END,
    CASE WHEN i<=104 OR i>=144 THEN '粤菜' WHEN i<=106 OR i BETWEEN 120 AND 131 THEN '火锅'
         WHEN i<120 THEN '川菜' ELSE '日料' END,
    CASE WHEN i=145 THEN '暂停营业' ELSE '营业中' END,
    CASE WHEN i%3=0 THEN '木质装潢，适合聚餐' ELSE '明亮的沿街餐厅' END,
    CASE WHEN i=112 THEN '地址不详' WHEN i=113 THEN '测试街 201，91'
         WHEN i=114 THEN '东街' ELSE '示范路 '||i||' 号 ('||(121.47+(i%10)*0.005)||'，31.23)' END,
    CASE WHEN i=114 THEN '{"坐标":"121.47,31.23"}' WHEN i=115 THEN '非法 JSON'
         ELSE '{"露台":true,"开业":"2020-01-01","网址":"https://example.org","风格":"简约","面积":50}' END,
    i=146
FROM generate_series(101,150) i JOIN brand b ON b.id=CASE
    WHEN i<=102 THEN 1 WHEN i=103 THEN 2 WHEN i=104 THEN 3 WHEN i<=106 THEN 4
    WHEN i<120 THEN 5 WHEN i<=131 THEN 6 WHEN i<=143 THEN 7+i%2 ELSE 3 END;
SELECT setval(pg_get_serial_sequence('restaurant','id'),150);

INSERT INTO restaurant_spec(id,avg_price,seat_count,floor_area_m2,opened_at)
SELECT id, CASE id WHEN 101 THEN 92 WHEN 102 THEN 88 WHEN 103 THEN 110 WHEN 104 THEN 96
    WHEN 107 THEN 100 WHEN 108 THEN 0 WHEN 110 THEN 80 WHEN 111 THEN 90 ELSE 60+id%73 END,
    30+id%40,150,date '2022-01-01' FROM restaurant WHERE id<>109;
INSERT INTO restaurant_location(id,district,metro_distance_m)
SELECT id,CASE WHEN id<=104 THEN '人民广场' WHEN id%2=0 THEN '陆家嘴' ELSE '静安寺' END,
       id*3 FROM restaurant WHERE id<>112;
UPDATE restaurant_location SET longitude=121.47+(id%10)*0.005,latitude=31.23,
    location=ST_SetSRID(ST_MakePoint(121.47+(id%10)*0.005,31.23),4326)::geography
WHERE id NOT IN (113,114);

INSERT INTO restaurant_facility(restaurant_id,facility_code,facility_name,extra_info)
SELECT r.id,f.code,f.name,CASE WHEN r.id=101 AND f.n=1 THEN '包间最低消费 500 元'
    WHEN r.id=105 AND f.n=2 THEN '停车每小时 10 元' END
FROM restaurant r CROSS JOIN (VALUES (1,'private_room','包间'),(2,'parking','停车场'),
    (3,'wifi','WiFi'),(4,'accessible','无障碍'),(5,'takeout','外卖'),(6,'pet_friendly','宠物友好')) f(n,code,name)
WHERE (r.id<=104 AND ((f.n=1 AND r.id<>102) OR (f.n=2 AND r.id<>104)))
    OR (r.id>104 AND f.n<=2+r.id%5);
INSERT INTO dish(restaurant_id,name,category,price,is_signature,spicy_level,description)
SELECT id,CASE WHEN n>1 THEN '时令菜'||n WHEN id=105 THEN '毛肚' WHEN id=106 THEN '虾滑'
    WHEN cuisine='粤菜' THEN '白切鸡' WHEN cuisine='川菜' THEN '水煮鱼'
    WHEN cuisine='火锅' THEN '牛肉' ELSE '寿司' END,
    CASE WHEN n=1 THEN '招牌菜' ELSE '主菜' END,
    CASE WHEN id=107 AND n=2 THEN NULL ELSE n*8 END,n=1,
    CASE WHEN cuisine='川菜' THEN 2 ELSE 0 END,'当日现做'
FROM restaurant CROSS JOIN generate_series(1,6) n;
INSERT INTO business_hour(restaurant_id,day_of_week,open_time,close_time,is_closed)
SELECT id,d, CASE WHEN id=147 AND d=5 THEN time '22:00' WHEN id=106 THEN time '18:00' ELSE time '17:00' END,
    CASE WHEN id=147 AND d=5 THEN time '02:00' WHEN id=106 THEN time '23:00' ELSE time '21:30' END,false
FROM restaurant CROSS JOIN generate_series(1,7) d WHERE id<>119 AND NOT(id=147 AND d=6);
INSERT INTO business_hour(restaurant_id,day_of_week,is_closed) VALUES(147,6,true);
INSERT INTO business_hour(restaurant_id,day_of_week,open_time,close_time)
SELECT id,d,'11:00','14:00' FROM restaurant CROSS JOIN generate_series(1,7) d WHERE id IN (148,107);
INSERT INTO review(restaurant_id,user_name,rating,content,created_at)
SELECT id,'食客'||n,CASE WHEN n<=CASE WHEN id=111 THEN 49 WHEN id=107 THEN 50
    WHEN id BETWEEN 132 AND 143 THEN id-130 WHEN id IN (108,109) THEN 80 ELSE 6 END THEN 5 ELSE 4 END,
    CASE WHEN id=101 AND n=1 THEN '包间安静' WHEN n=2 THEN NULL ELSE '菜品新鲜' END,
    timestamptz '2026-12-28 12:00:00+08' - n*interval '1 day'
FROM restaurant CROSS JOIN generate_series(1,100) n WHERE id<>110 AND (n<=20 OR id IN (107,108,109,111));
