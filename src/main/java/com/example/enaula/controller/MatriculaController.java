
package com.example.enaula.controller;

import com.example.enaula.dto.MatriculaResponseDTO;
import com.example.enaula.dto.NotificacaoResponseDTO;
import com.example.enaula.dto.RecusaMatriculaRequestDTO;
import com.example.enaula.entity.Aluno;
import com.example.enaula.entity.Professor;
import com.example.enaula.service.MatriculaService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class MatriculaController {

    private final MatriculaService matriculaService;

    // Prazo configurável para cancelamento.
    // Padrão: 24 horas.
    @Value("${enaula.cancelamento.horas-antecedencia:24}")
    private int horasAntecedenciaParaCancelar;

    // =========================================
    // ALUNO SOLICITA MATRÍCULA
    // =========================================

    @PostMapping("/aulas/{aulaId}/matriculas")
    public ResponseEntity<MatriculaResponseDTO> solicitar(
            @PathVariable Long aulaId,
            @AuthenticationPrincipal Aluno aluno) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(matriculaService.solicitar(aulaId, aluno));
    }

    // =========================================
    // ALUNO CONSULTA SUAS MATRÍCULAS
    // HU18 - MINHAS MATRÍCULAS
    // =========================================

    @GetMapping("/matriculas/minhas")
    public ResponseEntity<List<MatriculaResponseDTO>> listarMinhasMatriculas(
            @AuthenticationPrincipal Aluno aluno) {

        return ResponseEntity.ok(
                matriculaService.listarMinhasMatriculas(aluno)
        );
    }

    // =========================================
    // PROFESSOR CONSULTA MATRÍCULAS PENDENTES
    // =========================================

    @GetMapping("/aulas/{aulaId}/matriculas/pendentes")
    public ResponseEntity<List<MatriculaResponseDTO>> listarPendentes(
            @PathVariable Long aulaId,
            @AuthenticationPrincipal Professor professor) {

        return ResponseEntity.ok(
                matriculaService.listarPendentes(aulaId, professor)
        );
    }

    // =========================================
    // PROFESSOR ACEITA MATRÍCULA
    // =========================================

    @PatchMapping("/matriculas/{matriculaId}/aceitar")
    public ResponseEntity<MatriculaResponseDTO> aceitar(
            @PathVariable Long matriculaId,
            @AuthenticationPrincipal Professor professor) {

        return ResponseEntity.ok(
                matriculaService.aceitar(matriculaId, professor)
        );
    }

    // =========================================
    // PROFESSOR RECUSA MATRÍCULA
    // =========================================

    @PatchMapping("/matriculas/{matriculaId}/recusar")
    public ResponseEntity<MatriculaResponseDTO> recusar(
            @PathVariable Long matriculaId,
            @Valid @RequestBody RecusaMatriculaRequestDTO dto,
            @AuthenticationPrincipal Professor professor) {

        return ResponseEntity.ok(
                matriculaService.recusar(
                        matriculaId,
                        dto.motivo(),
                        professor
                )
        );
    }

    // =========================================
    // ALUNO CANCELA MATRÍCULA
    // =========================================

    @PatchMapping("/matriculas/{matriculaId}/cancelar")
    public ResponseEntity<String> cancelar(
            @PathVariable Long matriculaId,
            @AuthenticationPrincipal Aluno aluno) {

        String mensagem = matriculaService.cancelar(
                matriculaId,
                aluno,
                horasAntecedenciaParaCancelar
        );

        return ResponseEntity.ok(mensagem);
    }

    // =========================================
    // ALUNO CONSULTA NOTIFICAÇÕES
    // =========================================

    @GetMapping("/notificacoes/minhas")
    public ResponseEntity<List<NotificacaoResponseDTO>> minhasNotificacoes(
            @AuthenticationPrincipal Aluno aluno) {

        return ResponseEntity.ok(
                matriculaService.minhasNotificacoes(aluno)
        );
    }

    // =========================================
    // PROFESSOR CONSULTA TODAS AS MATRÍCULAS
    // =========================================

    @GetMapping("/aulas/{aulaId}/matriculas")
    public ResponseEntity<List<MatriculaResponseDTO>> listarTodasDaAula(
            @PathVariable Long aulaId,
            @AuthenticationPrincipal Professor professor) {

        return ResponseEntity.ok(
                matriculaService.listarTodasDaAula(aulaId, professor)
        );
    }
}
