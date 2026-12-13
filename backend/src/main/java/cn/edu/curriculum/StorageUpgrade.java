package cn.edu.curriculum;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 扩容旧MySQL库的试调数据列。 */
@Component
@DependsOnDatabaseInitialization
public class StorageUpgrade implements InitializingBean {

  private final JdbcTemplate jdbc;

  public StorageUpgrade(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void afterPropertiesSet() {
    String product = jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getDatabaseProductName());
    if (!"MySQL".equalsIgnoreCase(product)) return;
    var types = jdbc.query(
      "SELECT DATA_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='schedule_scenario' AND COLUMN_NAME='payload'",
      (r, n) -> r.getString(1)
    );
    if (types.size() == 1 && "text".equalsIgnoreCase(types.get(0))) {
      jdbc.execute("ALTER TABLE schedule_scenario MODIFY COLUMN payload MEDIUMTEXT NOT NULL");
      LoggerFactory.getLogger(StorageUpgrade.class).info("Expanded schedule_scenario.payload to MEDIUMTEXT");
    }
  }
}
