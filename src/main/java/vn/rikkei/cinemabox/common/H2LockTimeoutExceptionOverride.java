package vn.rikkei.cinemabox.common;

import com.zaxxer.hikari.SQLExceptionOverride;
import java.sql.SQLException;

/** H2 hết thời gian chờ khóa không làm hỏng connection; cần giữ nó để rollback. */
public class H2LockTimeoutExceptionOverride implements SQLExceptionOverride {
    @java.lang.Override
    public Override adjudicate(SQLException exception) {
        if (exception.getErrorCode() == 50200 && "HYT00".equals(exception.getSQLState())) {
            return Override.DO_NOT_EVICT;
        }
        return Override.CONTINUE_EVICT;
    }
}
