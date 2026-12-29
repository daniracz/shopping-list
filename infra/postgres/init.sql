-- Separate databases (and owners) for the app and Keycloak on the same instance.
CREATE USER shopping WITH PASSWORD 'shopping';
CREATE DATABASE shopping OWNER shopping;

CREATE USER keycloak WITH PASSWORD 'keycloak';
CREATE DATABASE keycloak OWNER keycloak;
