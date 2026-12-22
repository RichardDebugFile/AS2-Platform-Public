package edi.alerts.web;

import edi.alerts.cert.CertExpiryWatch;
import edi.alerts.data.DataQueryExecutor;
import edi.alerts.data.DataRuleRunner;
import edi.alerts.data.QueryResult;
import edi.alerts.rules.AlertRule;
import edi.alerts.rules.CertAlertRule;
import edi.alerts.rules.DataAlertRule;
import edi.alerts.rules.RuleRequest;
import edi.alerts.rules.RuleService;
import edi.alerts.rules.RuleView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reglas de alerta (HU-21). El gateway deja consultar a cualquier usuario con sesion y modificar solo a
 * ADMIN; el usuario llega en {@code X-User-Name}.
 */
@RestController
@RequestMapping("/api/alerts/rules")
public class AlertRulesController {

    private final RuleService rules;
    private final DataQueryExecutor executor;
    private final DataRuleRunner dataRunner;
    private final CertExpiryWatch certWatch;

    public AlertRulesController(RuleService rules, DataQueryExecutor executor, DataRuleRunner dataRunner,
            CertExpiryWatch certWatch) {
        this.rules = rules;
        this.executor = executor;
        this.dataRunner = dataRunner;
        this.certWatch = certWatch;
    }

    public record EnabledRequest(@NotNull Boolean enabled) {
    }

    public record SnoozeRequest(@NotNull @Min(1) @Max(10080) Long minutes) {
    }

    public record PreviewRequest(@NotBlank String sql, @Min(1) @Max(500) Integer maxRows) {
    }

    @GetMapping
    public List<RuleView> list() {
        return rules.list();
    }

    @GetMapping("/{id}")
    public RuleView get(@PathVariable UUID id) {
        return rules.view(id);
    }

    @PostMapping("/api")
    public ResponseEntity<RuleView> createApi(@Valid @RequestBody RuleRequest req,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(rules.createApi(req, SmtpConfigController.actor(user)));
    }

    @PostMapping("/data")
    public ResponseEntity<RuleView> createData(@Valid @RequestBody RuleRequest req,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(rules.createData(req, SmtpConfigController.actor(user)));
    }

    /** Ejecuta una consulta sin guardarla ni avisar, para probarla desde el editor. */
    @PostMapping("/data/preview")
    public QueryResult previewSql(@Valid @RequestBody PreviewRequest req) {
        return executor.run(req.sql(), req.maxRows() == null ? 20 : req.maxRows());
    }

    @PutMapping("/{id}")
    public RuleView update(@PathVariable UUID id, @Valid @RequestBody RuleRequest req,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return rules.update(id, req, SmtpConfigController.actor(user));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        rules.delete(id, SmtpConfigController.actor(user));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/enabled")
    public RuleView enabled(@PathVariable UUID id, @Valid @RequestBody EnabledRequest req,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return rules.setEnabled(id, req.enabled(), SmtpConfigController.actor(user));
    }

    @PostMapping("/{id}/snooze")
    public RuleView snooze(@PathVariable UUID id, @Valid @RequestBody SnoozeRequest req,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return rules.snooze(id, req.minutes(), SmtpConfigController.actor(user));
    }

    @DeleteMapping("/{id}/snooze")
    public RuleView unsnooze(@PathVariable UUID id,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return rules.unsnooze(id, SmtpConfigController.actor(user));
    }

    /** Ejecuta la consulta de una regla DATA y muestra las filas, sin avisar. */
    @PostMapping("/{id}/preview")
    public QueryResult preview(@PathVariable UUID id) {
        if (!(rules.get(id) instanceof DataAlertRule d)) {
            throw new IllegalArgumentException("Solo las reglas DATA tienen vista previa");
        }
        return executor.run(d.getSqlText(), d.getMaxRows());
    }

    /** Evalua ahora una regla DATA o la vigilancia de certificados, con sus reglas de aviso normales. */
    @PostMapping("/{id}/run-now")
    public Object runNow(@PathVariable UUID id) {
        AlertRule rule = rules.get(id);
        return switch (rule) {
            case DataAlertRule d -> dataRunner.run(d.getId());
            case CertAlertRule c -> certWatch.run();
            default -> throw new IllegalArgumentException("Las reglas API se evaluan con cada llamada");
        };
    }
}
