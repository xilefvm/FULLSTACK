package com.nominarix.batch.processor;

import com.nominarix.domain.model.ContractType;
import com.nominarix.domain.model.PayrollInputRecord;
import com.nominarix.domain.model.ProcessedPayroll;
import com.nominarix.domain.service.PayrollCalculator;
import com.nominarix.domain.service.PayrollValidator;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Procesador de cada registro de nómina dentro del chunk: valida reglas de negocio y calcula importes.
 *
 * <p><b>Por qué {@code @StepScope}:</b> Permite inyectar el {@code jobExecutionId} real de la ejecución
 * en curso para asociar cada nómina calculada con su lote de origen.</p>
 */
@Component
@StepScope
public class PayrollItemProcessor implements ItemProcessor<PayrollInputRecord, ProcessedPayroll> {

    private final PayrollValidator validator;
    private final PayrollCalculator calculator;
    private final Long jobExecutionId;

    public PayrollItemProcessor(
            PayrollValidator validator,
            PayrollCalculator calculator,
            @Value("#{stepExecution.jobExecutionId}") Long jobExecutionId
    ) {
        this.validator = validator;
        this.calculator = calculator;
        this.jobExecutionId = jobExecutionId;
    }

    /**
     * Valida el registro entrante y calcula su nómina neta.
     *
     * @param item Registro leído del fichero.
     * @return {@link ProcessedPayroll} listo para persistir.
     */
    @Override
    public ProcessedPayroll process(PayrollInputRecord item) {
        ContractType contractType = validator.validateAndParseContract(item);
        return calculator.calculate(item, contractType, jobExecutionId);
    }
}
