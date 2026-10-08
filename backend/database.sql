-- ============================================
-- MNP Management System - Database Setup
-- STEP 7: Run this file in MySQL Workbench
-- ============================================

CREATE DATABASE IF NOT EXISTS mnp_system;
USE mnp_system;

-- -------------------------------------------------
-- Table: users (customers who register)
-- -------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
    id INT AUTO_INCREMENT PRIMARY KEY,
    full_name VARCHAR(100) NOT NULL,
    email VARCHAR(100) NOT NULL UNIQUE,
    mobile VARCHAR(15) NOT NULL,
    password VARCHAR(255) NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- -------------------------------------------------
-- Table: mnp_requests (each porting request)
-- -------------------------------------------------
CREATE TABLE IF NOT EXISTS mnp_requests (
    id INT AUTO_INCREMENT PRIMARY KEY,
    request_id VARCHAR(20) NOT NULL UNIQUE,
    user_id INT NOT NULL,
    mobile VARCHAR(15) NOT NULL,
    current_network VARCHAR(50) NOT NULL,
    new_network VARCHAR(50) NOT NULL,
    upc_code VARCHAR(30) NOT NULL,
    notes TEXT,
    status ENUM('Pending', 'Approved', 'Rejected', 'Completed') DEFAULT 'Pending',
    submitted_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES users(id)
);

-- -------------------------------------------------
-- Table: admin (staff accounts)
-- -------------------------------------------------
CREATE TABLE IF NOT EXISTS admin (
    id INT AUTO_INCREMENT PRIMARY KEY,
    full_name VARCHAR(100) NOT NULL,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL
);

-- -------------------------------------------------
-- Sample data (for testing)
-- Passwords are salted PBKDF2 hashes: '123456' and 'admin123'.
-- Legacy SHA-256-hex and plain-text rows still work: login auto-upgrades them.
-- -------------------------------------------------
INSERT IGNORE INTO users (full_name, email, mobile, password) VALUES
('John Doe', 'john@example.com', '0712345678', 'pbkdf2$65000$oe9Yj/RqfY4FFgDb1rJNjg==$pGB3NeHkUtW+a7PRdGd2oNYsFahgCuXCyPmk5Mi1kXk=');

INSERT IGNORE INTO mnp_requests (request_id, user_id, mobile, current_network, new_network, upc_code, notes, status) VALUES
('MNP-1001', 1, '0712345678', 'Network A', 'Network B', 'MNP123456789', 'Port as soon as possible', 'Pending'),
('MNP-1002', 1, '0798765432', 'Network B', 'Network C', 'MNP987654321', NULL, 'Completed');

INSERT IGNORE INTO admin (full_name, username, password) VALUES
('System Admin', 'admin', 'pbkdf2$65000$C0UTBSXvgcysj0sfjvGDQQ==$XLcSF8MRLmWzd7VlPM30bAE1jrygf7GV+IukZ8fKWUE=');