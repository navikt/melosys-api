ALTER TABLE trygdeavgiftsperiode ADD (
    beregningsdetaljer CLOB NULL,
    CONSTRAINT chk_trygdeavgiftsperiode_beregningsdetaljer_json CHECK (beregningsdetaljer IS JSON)
);
