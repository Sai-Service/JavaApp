
package com.sai.erp.master.service;

import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SsSrCarryForwardService {

    private static final Logger logger =
            LoggerFactory.getLogger(SsSrCarryForwardService.class);

    private static final String MAIN_TABLE =
            "APPS.SS_SR_CARRY_FOR_RATIO";

    private static final String HISTORY_TABLE =
            "APPS.SS_SR_CARRY_FOR_RATIO_HIST";

    private static final String GATEPASS_TABLE =
            "APPS.SS_GATE_PASS_SERVICE";

    private static final String LOG_TABLE =
            "APPS.SS_SR_RATIO_SCHED_LOG";

    /*
     * Wait for 5 minutes of upload inactivity.
     */
    private static final int WAIT_MINUTES = 5;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    // ============================================================
    // 1. GET ELIGIBLE LOCATIONS
    // ============================================================

    public List<String> getEligibleLocations() {

        String sql =
                "SELECT T.LOCATION " +
                "FROM " + MAIN_TABLE + " T " +

                "WHERE T.LOCATION IS NOT NULL " +

                "AND T.CREATION_DATE >= TRUNC(SYSDATE, 'MM') " +

                "AND T.CREATION_DATE < " +
                "    ADD_MONTHS(TRUNC(SYSDATE, 'MM'), 1) " +

                "GROUP BY T.LOCATION " +

                "HAVING MAX(T.CREATION_DATE) <= " +
                "       SYSDATE - (? / 1440) " +

                "AND NOT EXISTS ( " +
                "    SELECT 1 " +
                "    FROM " + LOG_TABLE + " L " +

                "    WHERE UPPER(TRIM(L.LOCATION)) = " +
                "          UPPER(TRIM(T.LOCATION)) " +

                "    AND L.STOCK_MONTH = TRUNC(SYSDATE, 'MM') " +

                "    AND L.STATUS = 'SUCCESS' " +
                ") " +

                "ORDER BY T.LOCATION";

        return jdbcTemplate.queryForList(
                sql,
                String.class,
                WAIT_MINUTES
        );
    }


    // ============================================================
    // 2. PROCESS ONE LOCATION
    // ============================================================

    @Transactional(rollbackFor = Exception.class)
    public void processLocation(String location) throws Exception {

        if (location == null ||
                location.trim().isEmpty()) {

            throw new Exception("Location cannot be blank.");
        }

        /*
         * Prevent processing the same location again
         * after successful completion for the current month.
         */
        if (isAlreadyProcessed(location)) {

            logger.info(
                    "Location already processed for this month: {}",
                    location);

            return;
        }

        /*
         * Validate that all main-table columns required
         * for carry-forward are available in history.
         */
        validateHistoryColumns();

        /*
         * PROCESSING log is part of this transaction.
         */
        updateProcessingLog(
                location,
                "PROCESSING",
                "Processing started."
        );

        logger.info(
                "Starting processing for location: {}",
                location);


        // --------------------------------------------------------
        // STEP 1: DELETE DELIVERED RECORDS FROM HISTORY ONLY
        // --------------------------------------------------------

        int deletedDeliveredHistory =
                deleteDeliveredHistoryRecords(location);

        logger.info(
                "Delivered records deleted from history table for {}: {}",
                location,
                deletedDeliveredHistory
        );


        // --------------------------------------------------------
        // STEP 2: INSERT UNDELIVERED HISTORY RECORDS INTO MAIN
        // --------------------------------------------------------

        String insertSql =
                buildCarryForwardInsertSql();

        int insertedRecords =
                jdbcTemplate.update(
                        insertSql,
                        location
                );

        logger.info(
                "Undelivered history records inserted into main for {}: {}",
                location,
                insertedRecords
        );


        // --------------------------------------------------------
        // STEP 3: DELETE HISTORY RECORDS AFTER SUCCESSFUL INSERT
        // --------------------------------------------------------

        int deletedCarriedHistory =
                deleteSuccessfullyCarriedHistoryRecords(location);

        logger.info(
                "Successfully carried history records deleted for {}: {}",
                location,
                deletedCarriedHistory
        );


        // --------------------------------------------------------
        // STEP 4: MARK LOCATION SUCCESSFUL
        // --------------------------------------------------------

        updateProcessingLog(
                location,
                "SUCCESS",
                "Processing completed. " +
                "Delivered history deleted: " +
                deletedDeliveredHistory +
                ", carried forward: " +
                insertedRecords +
                ", history cleaned: " +
                deletedCarriedHistory
        );

        logger.info(
                "Processing completed successfully for location: {}",
                location);
    }


    // ============================================================
    // 3. DELETE DELIVERED RECORDS FROM HISTORY ONLY
    // ============================================================

    private int deleteDeliveredHistoryRecords(String location) {

        /*
         * Match using:
         *
         * G.VEHICLE_NO = H.REGISTRATION_NO
         * G.SERVICE_REQUEST_NUMBER = H.JOB_CARD_NO
         *
         * LOCATION and SERVICE_LOCATION are not compared.
         *
         * IMPORTANT:
         * This DELETE statement targets HISTORY_TABLE only.
         */

        String sql =
                "DELETE FROM " + HISTORY_TABLE + " H " +

                "WHERE UPPER(TRIM(H.LOCATION)) = UPPER(TRIM(?)) " +

                "AND EXISTS ( " +
                "    SELECT 1 " +
                "    FROM " + GATEPASS_TABLE + " G " +

                "    WHERE UPPER(TRIM(G.VEHICLE_NO)) = " +
                "          UPPER(TRIM(H.REGISTRATION_NO)) " +

                "    AND UPPER(TRIM(G.SERVICE_REQUEST_NUMBER)) = " +
                "          UPPER(TRIM(H.JOB_CARD_NO)) " +
                ")";

        return jdbcTemplate.update(
                sql,
                location
        );
    }


    // ============================================================
    // 4. VALIDATE MAIN AND HISTORY TABLE COLUMNS
    // ============================================================

    private void validateHistoryColumns() throws Exception {

        /*
         * Every main-table column used in the INSERT
         * must also exist in the history table.
         *
         * MOVED_AT exists only in history and is excluded
         * from the main-table insert.
         */

        String sql =
                "SELECT COUNT(*) " +

                "FROM ALL_TAB_COLUMNS M " +

                "WHERE M.OWNER = 'APPS' " +
                "AND M.TABLE_NAME = 'SS_SR_CARRY_FOR_RATIO' " +

                "AND NOT EXISTS ( " +

                "    SELECT 1 " +
                "    FROM ALL_TAB_COLUMNS H " +

                "    WHERE H.OWNER = 'APPS' " +
                "    AND H.TABLE_NAME = 'SS_SR_CARRY_FOR_RATIO_HIST' " +

                "    AND H.COLUMN_NAME = M.COLUMN_NAME " +

                ")";

        Integer missingColumns =
                jdbcTemplate.queryForObject(
                        sql,
                        Integer.class
                );

        if (missingColumns == null || missingColumns > 0) {

            throw new Exception(
                    "History table does not contain all the columns " +
                    "required by the main table. Please verify table structure.");
        }


        /*
         * Check required history columns.
         */
        String requiredColumnSql =
                "SELECT COUNT(*) " +
                "FROM ALL_TAB_COLUMNS " +
                "WHERE OWNER = 'APPS' " +
                "AND TABLE_NAME = 'SS_SR_CARRY_FOR_RATIO_HIST' " +
                "AND COLUMN_NAME IN " +
                "('LOCATION', 'REGISTRATION_NO', 'JOB_CARD_NO', " +
                " 'CREATION_DATE', 'MOVED_AT')";

        Integer requiredCount =
                jdbcTemplate.queryForObject(
                        requiredColumnSql,
                        Integer.class
                );

        if (requiredCount == null || requiredCount < 5) {

            throw new Exception(
                    "Required history columns are missing.");
        }
    }


    // ============================================================
    // 5. BUILD DYNAMIC INSERT SQL
    // ============================================================

    private String buildCarryForwardInsertSql() throws Exception {

        /*
         * Read original main-table columns.
         *
         * MOVED_AT is not present in the main table,
         * so it is automatically excluded.
         *
         * STOCK_MONTH and ARCHIVED_DATE are not used.
         */

        String columnSql =
                "SELECT COLUMN_NAME " +
                "FROM ALL_TAB_COLUMNS " +

                "WHERE OWNER = 'APPS' " +
                "AND TABLE_NAME = 'SS_SR_CARRY_FOR_RATIO' " +

                "ORDER BY COLUMN_ID";

        List<String> columns =
                jdbcTemplate.queryForList(
                        columnSql,
                        String.class
                );

        if (columns == null || columns.isEmpty()) {

            throw new Exception(
                    "Unable to retrieve main table columns.");
        }

        boolean hasLocation = false;
        boolean hasRegistrationNo = false;
        boolean hasJobCardNo = false;
        boolean hasCreationDate = false;

        StringBuilder insertColumns =
                new StringBuilder();

        StringBuilder selectColumns =
                new StringBuilder();

        StringBuilder historyInnerColumns =
                new StringBuilder();

        int columnCount = 0;

        for (String column : columns) {

            if (column == null) {
                continue;
            }

            column = column.toUpperCase(Locale.ENGLISH);

            if ("LOCATION".equals(column)) {
                hasLocation = true;
            }

            if ("REGISTRATION_NO".equals(column)) {
                hasRegistrationNo = true;
            }

            if ("JOB_CARD_NO".equals(column)) {
                hasJobCardNo = true;
            }

            if ("CREATION_DATE".equals(column)) {
                hasCreationDate = true;
            }

            if (columnCount > 0) {

                insertColumns.append(", ");
                selectColumns.append(", ");
                historyInnerColumns.append(", ");
            }

            insertColumns.append(column);

            /*
             * Assign current date to carried-forward records.
             */
            if ("CREATION_DATE".equals(column)) {

                selectColumns.append("SYSDATE");

            } else {

                selectColumns.append("X.").append(column);
            }

            historyInnerColumns.append("H.").append(column);

            columnCount++;
        }

        if (!hasLocation ||
                !hasRegistrationNo ||
                !hasJobCardNo ||
                !hasCreationDate) {

            throw new Exception(
                    "Required main-table columns missing. " +
                    "Required: LOCATION, REGISTRATION_NO, " +
                    "JOB_CARD_NO and CREATION_DATE.");
        }

        /*
         * All pending history records for this location
         * are considered.
         *
         * MOVED_AT is used to select the latest version
         * when duplicate history entries exist.
         *
         * Delivered records are excluded.
         *
         * Records already present in main are excluded.
         */

        String sql =
                "INSERT INTO " + MAIN_TABLE +
                " (" + insertColumns.toString() + ") " +

                "SELECT " + selectColumns.toString() + " " +

                "FROM ( " +

                "    SELECT " +
                historyInnerColumns.toString() + ", " +

                "           ROW_NUMBER() OVER ( " +

                "               PARTITION BY " +
                "                   UPPER(TRIM(H.LOCATION)), " +
                "                   UPPER(TRIM(H.REGISTRATION_NO)), " +
                "                   UPPER(TRIM(H.JOB_CARD_NO)) " +

                "               ORDER BY H.MOVED_AT DESC, " +
                "                        H.CREATION_DATE DESC " +

                "           ) RN " +

                "    FROM " + HISTORY_TABLE + " H " +

                "    WHERE UPPER(TRIM(H.LOCATION)) = " +
                "          UPPER(TRIM(?)) " +

                /*
                 * Exclude delivered records.
                 */
                "    AND NOT EXISTS ( " +

                "        SELECT 1 " +
                "        FROM " + GATEPASS_TABLE + " G " +

                "        WHERE UPPER(TRIM(G.VEHICLE_NO)) = " +
                "              UPPER(TRIM(H.REGISTRATION_NO)) " +

                "        AND UPPER(TRIM(G.SERVICE_REQUEST_NUMBER)) = " +
                "              UPPER(TRIM(H.JOB_CARD_NO)) " +

                "    ) " +

                ") X " +

                "WHERE X.RN = 1 " +

                /*
                 * Prevent duplicate insertion into main.
                 *
                 * Main table is only checked here.
                 * No deletion or update is performed on main.
                 */
                "AND NOT EXISTS ( " +

                "    SELECT 1 " +
                "    FROM " + MAIN_TABLE + " C " +

                "    WHERE UPPER(TRIM(C.LOCATION)) = " +
                "          UPPER(TRIM(X.LOCATION)) " +

                "    AND UPPER(TRIM(C.REGISTRATION_NO)) = " +
                "          UPPER(TRIM(X.REGISTRATION_NO)) " +

                "    AND UPPER(TRIM(C.JOB_CARD_NO)) = " +
                "          UPPER(TRIM(X.JOB_CARD_NO)) " +

                ")";

        return sql;
    }


    // ============================================================
    // 6. DELETE HISTORY AFTER SUCCESSFUL CARRY FORWARD
    // ============================================================

    private int deleteSuccessfullyCarriedHistoryRecords(
            String location) {

        /*
         * Delete only undelivered history records that have
         * a corresponding record in the main table.
         *
         * Main table is used only for EXISTS validation.
         *
         * No DELETE or UPDATE is performed on main.
         */

        String sql =
                "DELETE FROM " + HISTORY_TABLE + " H " +

                "WHERE UPPER(TRIM(H.LOCATION)) = UPPER(TRIM(?)) " +

                /*
                 * Do not delete delivered records here.
                 * They have already been deleted in STEP 1.
                 */
                "AND NOT EXISTS ( " +

                "    SELECT 1 " +
                "    FROM " + GATEPASS_TABLE + " G " +

                "    WHERE UPPER(TRIM(G.VEHICLE_NO)) = " +
                "          UPPER(TRIM(H.REGISTRATION_NO)) " +

                "    AND UPPER(TRIM(G.SERVICE_REQUEST_NUMBER)) = " +
                "          UPPER(TRIM(H.JOB_CARD_NO)) " +

                ") " +

                /*
                 * Delete history only if the matching record
                 * is available in the main table.
                 */
                "AND EXISTS ( " +

                "    SELECT 1 " +
                "    FROM " + MAIN_TABLE + " M " +

                "    WHERE UPPER(TRIM(M.LOCATION)) = " +
                "          UPPER(TRIM(H.LOCATION)) " +

                "    AND UPPER(TRIM(M.REGISTRATION_NO)) = " +
                "          UPPER(TRIM(H.REGISTRATION_NO)) " +

                "    AND UPPER(TRIM(M.JOB_CARD_NO)) = " +
                "          UPPER(TRIM(H.JOB_CARD_NO)) " +

                ")";

        return jdbcTemplate.update(
                sql,
                location
        );
    }


    // ============================================================
    // 7. CHECK WHETHER LOCATION IS ALREADY PROCESSED
    // ============================================================

    private boolean isAlreadyProcessed(String location) {

        String sql =
                "SELECT COUNT(*) " +
                "FROM " + LOG_TABLE + " L " +

                "WHERE UPPER(TRIM(L.LOCATION)) = UPPER(TRIM(?)) " +

                "AND L.STOCK_MONTH = TRUNC(SYSDATE, 'MM') " +

                "AND L.STATUS = 'SUCCESS'";

        Integer count =
                jdbcTemplate.queryForObject(
                        sql,
                        Integer.class,
                        location
                );

        return count != null && count > 0;
    }


    // ============================================================
    // 8. UPDATE PROCESSING / SUCCESS LOG
    // ============================================================

    private void updateProcessingLog(
            String location,
            String status,
            String remarks) {

        String sql =
                "MERGE INTO " + LOG_TABLE + " L " +

                "USING ( " +
                "    SELECT ? LOCATION, " +
                "           TRUNC(SYSDATE, 'MM') STOCK_MONTH " +
                "    FROM DUAL " +
                ") S " +

                "ON ( " +
                "    UPPER(TRIM(L.LOCATION)) = " +
                "    UPPER(TRIM(S.LOCATION)) " +

                "    AND L.STOCK_MONTH = S.STOCK_MONTH " +
                ") " +

                "WHEN MATCHED THEN UPDATE SET " +
                "    L.STATUS = ?, " +
                "    L.PROCESSED_DATE = SYSDATE, " +
                "    L.REMARKS = ? " +

                "WHEN NOT MATCHED THEN INSERT " +
                "    (LOCATION, STOCK_MONTH, PROCESSED_DATE, " +
                "     STATUS, REMARKS) " +

                "VALUES " +
                "    (S.LOCATION, S.STOCK_MONTH, SYSDATE, ?, ?)";

        jdbcTemplate.update(
                sql,
                location,
                status,
                remarks,
                status,
                remarks
        );
    }


    // ============================================================
    // 9. MARK LOCATION FAILED
    // ============================================================

    /*
     * This method executes in a separate transaction
     * after the main processing transaction rolls back.
     */

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markLocationFailed(
            String location,
            String errorMessage) {

        String remarks = errorMessage;

        if (remarks == null ||
                remarks.trim().isEmpty()) {

            remarks = "Unknown processing error.";
        }

        if (remarks.length() > 1000) {

            remarks = remarks.substring(0, 1000);
        }

        updateProcessingLog(
                location,
                "FAILED",
                remarks
        );
    }
}
