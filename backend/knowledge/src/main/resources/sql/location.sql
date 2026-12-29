INSERT INTO public.restaurant_location(id,longitude,latitude,location)
VALUES (?,?,?,ST_SetSRID(ST_MakePoint(?,?),4326)::geography)
ON CONFLICT (id) DO UPDATE SET longitude=excluded.longitude, latitude=excluded.latitude,
    location=excluded.location
WHERE restaurant_location.location IS NULL
