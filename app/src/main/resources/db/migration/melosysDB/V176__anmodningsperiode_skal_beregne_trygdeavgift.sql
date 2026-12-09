-- Nullbar uten DEFAULT, som er_fjernarbeid_twfa i V170: null betyr at valget ikke er gjort.
ALTER TABLE anmodningsperiode ADD skal_beregne_trygdeavgift NUMBER(1);
