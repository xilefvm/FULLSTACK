package com.nominarix.report;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * Spring Batch Tasklet that generates the PDF error report at the end of the job.
 */
@Component
public class GenerateErrorReportTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(GenerateErrorReportTasklet.class);

    private final PayrollErrorReportService reportService;

    public GenerateErrorReportTasklet(PayrollErrorReportService reportService) {
        this.reportService = reportService;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        var jobExecution = contribution.getStepExecution().getJobExecution();
        Path pdfPath = reportService.generateReport(jobExecution);
        jobExecution.getExecutionContext().putString("errorReportPath", pdfPath.toAbsolutePath().toString());
        log.info("Generated PDF error report for jobExecutionId={} at {}", jobExecution.getId(), pdfPath);
        return RepeatStatus.FINISHED;
    }
}
