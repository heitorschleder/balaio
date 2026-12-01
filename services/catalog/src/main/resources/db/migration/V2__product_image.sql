-- Product photos, in display order (position 0 is the main one). The catalog stores paths it serves
-- itself under /media/; the storefront proxies them (ADR 0013). There is no upload yet: the sample
-- catalog's images are generated in the repo (scripts/sample-images).
CREATE TABLE product_image (
    product_id UUID NOT NULL REFERENCES product (id),
    position   INT  NOT NULL CHECK (position >= 0),
    url        TEXT NOT NULL CHECK (url ~ '^/media/[a-z0-9][a-z0-9/-]*\.(svg|png|jpg|webp)$'),
    alt        TEXT NOT NULL,
    PRIMARY KEY (product_id, position)
);
