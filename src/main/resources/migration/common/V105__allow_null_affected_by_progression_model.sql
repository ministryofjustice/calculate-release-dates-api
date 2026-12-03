ALTER TABLE tranche_outcome ALTER COLUMN affected_by_progression_model DROP NOT NULL;
COMMENT ON COLUMN tranche_outcome.affected_by_progression_model IS E'Description: Whether the release dates were affected by the progression model. Null when a post-tranche event means the impact cannot be determined.\nSource System: CRDS';
