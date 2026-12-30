
package com.sai.erp.master.service;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SsSrCarryForwardScheduler {

    private static final Logger logger =
            LoggerFactory.getLogger(SsSrCarryForwardScheduler.class);

    @Autowired
    private SsSrCarryForwardService carryForwardService;

    /*
     * Prevent overlapping scheduler executions
     * within this application instance.
     */
    private final AtomicBoolean schedulerRunning =
            new AtomicBoolean(false);

    /*
     * Scheduler executes every minute.
     *
     * Location is processed only after 5 minutes
     * of upload inactivity.
     */
    @Scheduled(cron = "0 * * * * ?")
    public void runCarryForwardScheduler() {

        if (!schedulerRunning.compareAndSet(false, true)) {

            logger.info(
                    "Stock carry-forward scheduler is already running.");

            return;
        }

        try {

            logger.info("Stock carry-forward scheduler started.");

            List<String> locations =
                    carryForwardService.getEligibleLocations();

            if (locations == null || locations.isEmpty()) {

                logger.info(
                        "No eligible locations found for carry-forward.");

                return;
            }

            for (String location : locations) {

                if (location == null ||
                        location.trim().isEmpty()) {

                    continue;
                }

                try {

                    logger.info(
                            "Processing stock carry-forward for location: {}",
                            location);

                    carryForwardService.processLocation(location);

                    logger.info(
                            "Stock carry-forward completed for location: {}",
                            location);

                } catch (Exception e) {

                    logger.error(
                            "Stock carry-forward failed for location: {}",
                            location, e);

                    /*
                     * Processing transaction has rolled back.
                     * Record failure in a separate transaction.
                     */
                    try {

                        carryForwardService.markLocationFailed(
                                location,
                                e.getMessage()
                        );

                    } catch (Exception logException) {

                        logger.error(
                                "Unable to update failure log for location: {}",
                                location, logException);
                    }
                }
            }

            logger.info(
                    "Stock carry-forward scheduler completed.");

        } catch (Exception e) {

            logger.error(
                    "Error in stock carry-forward scheduler.",
                    e);

        } finally {

            schedulerRunning.set(false);
        }
    }
}
