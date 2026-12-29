-- Global, monotonically increasing change counter used by the sync protocol.
-- Clients pull "everything with version > N", so clock skew never matters.
CREATE SEQUENCE change_version_seq;

CREATE FUNCTION bump_version() RETURNS trigger AS $$
BEGIN
    NEW.version := nextval('change_version_seq');
    NEW.updated_at := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TABLE app_user (
    id           UUID PRIMARY KEY,          -- Keycloak "sub"
    display_name VARCHAR(255) NOT NULL,
    email        VARCHAR(255),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE household (
    id         UUID PRIMARY KEY,
    name       VARCHAR(100) NOT NULL,
    created_by UUID NOT NULL REFERENCES app_user (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE membership (
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    user_id      UUID NOT NULL REFERENCES app_user (id),
    role         VARCHAR(16) NOT NULL CHECK (role IN ('OWNER', 'MEMBER')),
    joined_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (household_id, user_id)
);
CREATE INDEX idx_membership_user ON membership (user_id);

CREATE TABLE invite (
    token        VARCHAR(64) PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    created_by   UUID NOT NULL REFERENCES app_user (id),
    expires_at   TIMESTAMPTZ NOT NULL,
    used_at      TIMESTAMPTZ,
    used_by      UUID REFERENCES app_user (id)
);

-- Lists and items use client-generated UUIDs (offline creation) and soft deletes
-- (tombstones) so deletions propagate through /sync.
CREATE TABLE shopping_list (
    id           UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    name         VARCHAR(100) NOT NULL,
    deleted      BOOLEAN NOT NULL DEFAULT false,
    version      BIGINT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_list_household_version ON shopping_list (household_id, version);

CREATE TABLE item (
    id         UUID PRIMARY KEY,
    list_id    UUID NOT NULL REFERENCES shopping_list (id) ON DELETE CASCADE,
    name       VARCHAR(200) NOT NULL,
    quantity   VARCHAR(50),
    note       VARCHAR(500),
    done       BOOLEAN NOT NULL DEFAULT false,
    added_by   UUID NOT NULL REFERENCES app_user (id),
    done_by    UUID REFERENCES app_user (id),
    deleted    BOOLEAN NOT NULL DEFAULT false,
    version    BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_item_list_version ON item (list_id, version);

CREATE TRIGGER trg_shopping_list_version BEFORE INSERT OR UPDATE ON shopping_list
    FOR EACH ROW EXECUTE FUNCTION bump_version();
CREATE TRIGGER trg_item_version BEFORE INSERT OR UPDATE ON item
    FOR EACH ROW EXECUTE FUNCTION bump_version();
