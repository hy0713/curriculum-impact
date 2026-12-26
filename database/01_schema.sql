CREATE DATABASE IF NOT EXISTS curriculum_impact CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE curriculum_impact;
CREATE TABLE IF NOT EXISTS curriculum_plan (
 id VARCHAR(64) PRIMARY KEY, name VARCHAR(200) NOT NULL, major VARCHAR(100) NOT NULL,
 version_label VARCHAR(50) NOT NULL, source VARCHAR(300) NOT NULL,
 graduation_credits DECIMAL(8,2) NOT NULL, direction_rule VARCHAR(1000) NOT NULL
);
CREATE TABLE IF NOT EXISTS plan_seed_state (
 plan_id VARCHAR(64) PRIMARY KEY, origin VARCHAR(20) NOT NULL,
 FOREIGN KEY (plan_id) REFERENCES curriculum_plan(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS course (
 id VARCHAR(64) PRIMARY KEY, plan_id VARCHAR(64) NOT NULL, code VARCHAR(80) NOT NULL,
 name VARCHAR(200) NOT NULL, credits DECIMAL(8,2) NOT NULL,
 semester VARCHAR(40) NOT NULL, period VARCHAR(20) NOT NULL,
 selection_group VARCHAR(80) NOT NULL, module VARCHAR(200) NOT NULL,
 included BOOLEAN NOT NULL, credit_semester INT NULL,
 source VARCHAR(300) NOT NULL, source_page INT NOT NULL, note VARCHAR(2000) NOT NULL,
 FOREIGN KEY (plan_id) REFERENCES curriculum_plan(id)
);
CREATE TABLE IF NOT EXISTS prerequisite (
 id VARCHAR(64) PRIMARY KEY, plan_id VARCHAR(64) NOT NULL,
 from_id VARCHAR(64) NULL, to_id VARCHAR(64) NULL,
 from_name VARCHAR(200) NOT NULL, to_name VARCHAR(200) NOT NULL,
 source VARCHAR(300) NOT NULL, source_page INT NOT NULL,
 note VARCHAR(2000) NOT NULL, enabled BOOLEAN NOT NULL,
 FOREIGN KEY (plan_id) REFERENCES curriculum_plan(id),
 FOREIGN KEY (from_id) REFERENCES course(id), FOREIGN KEY (to_id) REFERENCES course(id)
);
CREATE TABLE IF NOT EXISTS course_mapping (
 id VARCHAR(64) PRIMARY KEY, old_plan_id VARCHAR(64) NOT NULL, new_plan_id VARCHAR(64) NOT NULL,
 old_course_id VARCHAR(64) NULL, new_course_id VARCHAR(64) NULL,
 note VARCHAR(2000) NOT NULL,
 FOREIGN KEY (old_plan_id) REFERENCES curriculum_plan(id), FOREIGN KEY (new_plan_id) REFERENCES curriculum_plan(id),
 FOREIGN KEY (old_course_id) REFERENCES course(id), FOREIGN KEY (new_course_id) REFERENCES course(id),
 UNIQUE(old_plan_id, new_plan_id, old_course_id), UNIQUE(old_plan_id, new_plan_id, new_course_id)
);
CREATE TABLE IF NOT EXISTS schedule_scenario (
 id VARCHAR(64) PRIMARY KEY, name VARCHAR(200) NOT NULL, plan_id VARCHAR(64) NOT NULL,
 payload MEDIUMTEXT NOT NULL, created_at VARCHAR(50) NOT NULL,
 FOREIGN KEY (plan_id) REFERENCES curriculum_plan(id)
);
CREATE TABLE IF NOT EXISTS course_correspondence (
 id VARCHAR(64) PRIMARY KEY, old_plan_id VARCHAR(64) NOT NULL, new_plan_id VARCHAR(64) NOT NULL,
 payload TEXT NOT NULL,
 FOREIGN KEY (old_plan_id) REFERENCES curriculum_plan(id), FOREIGN KEY (new_plan_id) REFERENCES curriculum_plan(id)
);
CREATE TABLE IF NOT EXISTS correspondence_audit (
 id VARCHAR(64) PRIMARY KEY, correspondence_id VARCHAR(64) NOT NULL,
 action VARCHAR(30) NOT NULL, previous_payload TEXT NOT NULL, next_payload TEXT NOT NULL, changed_at VARCHAR(50) NOT NULL
);
CREATE TABLE IF NOT EXISTS curriculum_revision (
 id VARCHAR(64) PRIMARY KEY, name VARCHAR(200) NOT NULL,
 created_at VARCHAR(50) NOT NULL, finalized_at VARCHAR(50) NULL,
 edit_version INT NOT NULL, base_payload MEDIUMTEXT NOT NULL,
 draft_payload MEDIUMTEXT NOT NULL, review_payload MEDIUMTEXT NULL
);
