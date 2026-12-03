package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.prediction.MovementTraceRow;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovementTraceSchemaTest {

    @Test
    void everyColumnHasAValueAndTheNamesAreUnique() {
        Object[] values = new MovementTraceRow().values();
        assertEquals(MovementTraceRow.COLUMNS.length, values.length, "columns and values must line up");
        Set<String> names = new HashSet<>();
        for (String[] column : MovementTraceRow.COLUMNS) {
            assertTrue(names.add(column[0]), "duplicate column " + column[0]);
        }
    }

    @Test
    void theGeneratedTableTakesTheGeneratedInsert() throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite::memory:");
             Statement st = conn.createStatement()) {
            StringBuilder ddl = new StringBuilder("CREATE TABLE kryonac_movement_trace (id INTEGER PRIMARY KEY AUTOINCREMENT");
            for (String[] column : MovementTraceRow.COLUMNS) {
                ddl.append(", ").append(column[0]).append(' ').append(column[1]);
            }
            st.executeUpdate(ddl.append(')').toString());

            MovementTraceRow row = new MovementTraceRow();
            row.uuid = "u";
            row.name = "Steve";
            row.timestamp = 5L;
            row.belowBlock = "DIAMOND_BLOCK";
            row.belowDistance = 5.0;
            row.verdict = "over";
            row.offsetH = 0.079;
            row.sprintEntity = true;
            try (PreparedStatement ps = conn.prepareStatement(DatabaseManager.TRACE_INSERT_SQL)) {
                Object[] values = row.values();
                for (int i = 0; i < values.length; i++) {
                    ps.setObject(i + 1, values[i]);
                }
                ps.executeUpdate();
            }
            try (ResultSet rs = st.executeQuery(
                    "SELECT below_block, below_dist, verdict, off_h, sprint_entity FROM kryonac_movement_trace")) {
                assertTrue(rs.next());
                assertEquals("DIAMOND_BLOCK", rs.getString(1));
                assertEquals(5.0, rs.getDouble(2), 1.0E-9);
                assertEquals("over", rs.getString(3));
                assertEquals(0.079, rs.getDouble(4), 1.0E-9);
                assertEquals(1, rs.getInt(5));
            }
        }
    }
}
