// Genug – part of the Genug app.
// Copyright (C) 2026 Spex0. Licensed under the GNU GPL v3 or later (see LICENSE).
// Genug – GNU GPL v3 or later (see LICENSE).
package io.github.spex0.genug;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Runs the self test and rule update in the background, daily and after Snapchat updates. */
public class UpdateJob extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            Updater.run(this);
            jobFinished(params, false);
        }, "genug-update").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // retry later
    }
}
