SELECT jsonb_build_object(
    'id',r.id,'name',r.name,'brand',b.name,'brandDescription',b.description,'brandMetadata',b.metadata,
    'cuisine',r.cuisine,'status',r.status,'description',r.description,'metadata',r.metadata,'address',r.address,
    'price',nullif(s.avg_price,0),'seats',s.seat_count,'area',s.floor_area_m2,'opened',s.opened_at,
    'district',l.district,'metro',l.metro_distance_m,'longitude',l.longitude,'latitude',l.latitude,
    'facilities',coalesce((SELECT jsonb_agg(jsonb_build_object('code',facility_code,'name',facility_name,
        'note',extra_info) ORDER BY id) FROM public.restaurant_facility WHERE restaurant_id=r.id),'[]'),
    'dishes',coalesce((SELECT jsonb_agg(jsonb_build_object('name',name,'category',category,'price',price,
        'signature',is_signature,'spicy',spicy_level,'description',description) ORDER BY id)
        FROM public.dish WHERE restaurant_id=r.id),'[]'),
    'hours',coalesce((SELECT jsonb_agg(jsonb_build_object('day',day_of_week,'start',open_time,'end',close_time,
        'closed',is_closed) ORDER BY day_of_week,open_time) FROM public.business_hour WHERE restaurant_id=r.id),'[]'),
    'rating',v.rating,'reviews',v.reviews,'comments',coalesce(v.comments,'[]')
)::text
FROM public.restaurant r JOIN public.brand b ON b.id=r.brand_id
LEFT JOIN public.restaurant_spec s ON s.id=r.id
LEFT JOIN public.restaurant_location l ON l.id=r.id
CROSS JOIN LATERAL (
    SELECT avg(rating) rating,count(*) reviews,
           jsonb_agg(jsonb_build_object('id',id,'text',content,'date',created_at)
             ORDER BY created_at DESC,id DESC) FILTER (WHERE nullif(trim(content),'') IS NOT NULL) comments
    FROM public.review WHERE restaurant_id=r.id
) v
WHERE NOT r.is_deleted AND r.id IN (:ids)
