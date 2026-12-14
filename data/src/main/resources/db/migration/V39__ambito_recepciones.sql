ALTER TABLE recepciones ADD COLUMN area_id uuid;
ALTER TABLE recepciones ADD CONSTRAINT fk_recepciones_area_id FOREIGN KEY (area_id) REFERENCES areas (id);
