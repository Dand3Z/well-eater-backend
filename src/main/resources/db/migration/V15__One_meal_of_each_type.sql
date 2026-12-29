-- One breakfast, one lunch etc. in a day.
ALTER TABLE meals ADD CONSTRAINT uq_diet_day_id_type__meals UNIQUE (diet_day_id, type);
