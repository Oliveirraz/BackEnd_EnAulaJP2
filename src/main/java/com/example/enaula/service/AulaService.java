
package com.example.enaula.service;

import com.example.enaula.dto.AulaRequestDTO;
import com.example.enaula.dto.AulaResponseDTO;
import com.example.enaula.dto.daily.DailyJoinResponseDTO;
import com.example.enaula.dto.daily.DailyRoomResponseDTO;
import com.example.enaula.entity.*;
import com.example.enaula.exception.ResourceNotFoundException;
import com.example.enaula.mapper.AulaMapper;
import com.example.enaula.repository.AulaRepository;
import com.example.enaula.repository.MateriaRepository;
import com.example.enaula.repository.MatriculaRepository;
import com.example.enaula.repository.TabelaPrecoRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.http.Method;

import jakarta.servlet.http.HttpServletResponse;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AulaService {

    private final AulaRepository aulaRepository;
    private final MateriaRepository materiaRepository;
    private final TabelaPrecoRepository tabelaPrecoRepository;
    private final AulaMapper aulaMapper;
    private final DailyService dailyService;
    private final MatriculaRepository matriculaRepository;
    private final EmailService emailService;
    private final MinioClient minioClient;

    @Value("${minio.bucket.gravacoes}")
    private String bucketGravacoes;

    @Value("${minio.public-url:${minio.url:http://localhost:9000}}")
    private String minioPublicUrl;

    @Value("${minio.access-key:minioadmin}")
    private String minioAccessKey;

    @Value("${minio.secret-key:minioadmin}")
    private String minioSecretKey;

    @Value("${enaula.gravacao.link-validade-segundos:86400}")
    private int validadeLinkGravacaoSegundos;

    @Value("${enaula.gravacao.retencao-dias:30}")
    private long diasRetencaoGravacao;

    private static final List<String> TIPOS_VIDEO_PERMITIDOS = List.of(
            "video/webm",
            "video/mp4"
    );

    private static final long TAMANHO_MAXIMO_GRAVACAO =
            500L * 1024 * 1024;

    // =====================================================
    // CADASTRAR AULA
    // =====================================================

    public AulaResponseDTO cadastrarAula(
            AulaRequestDTO dto,
            Professor professor
    ) {

        Materia materia = materiaRepository.findById(dto.materiaId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Matéria não encontrada"
                ));

        validarMateriaDoProfessor(materia, professor);
        validarHorarioSemConflito(dto, professor, null);
        validarFormatoEParticipantes(dto);
        validarValorMinimo(dto.valorAula(), professor);

        Aula aula = aulaMapper.toEntity(dto, materia, professor);

        return aulaMapper.toResponseDTO(
                aulaRepository.save(aula)
        );
    }

    // =====================================================
    // LISTAR AULAS
    // =====================================================

    public List<AulaResponseDTO> listarAulas(Professor professor) {

        return aulaRepository.findAllByProfessor(professor)
                .stream()
                .map(aulaMapper::toResponseDTO)
                .toList();
    }

    // =====================================================
    // BUSCAR AULA POR ID
    // =====================================================

    public AulaResponseDTO buscarPorId(
            Long id,
            Professor professor
    ) {

        return aulaMapper.toResponseDTO(
                buscarEValidarPosse(id, professor)
        );
    }

    // =====================================================
    // ATUALIZAR AULA
    // =====================================================

    public AulaResponseDTO atualizarAula(
            Long id,
            AulaRequestDTO dto,
            Professor professor
    ) {

        Aula aula = buscarEValidarPosse(id, professor);

        Materia materia = materiaRepository.findById(dto.materiaId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Matéria não encontrada"
                ));

        validarMateriaDoProfessor(materia, professor);
        validarHorarioSemConflito(dto, professor, id);
        validarFormatoEParticipantes(dto);
        validarValorMinimo(dto.valorAula(), professor);

        aula.setMateria(materia);
        aula.setData(dto.data());
        aula.setHorario(dto.horario());
        aula.setDuracao(dto.duracao());
        aula.setModalidade(dto.modalidade());
        aula.setFormato(dto.formato());
        aula.setValorAula(dto.valorAula());
        aula.setQuantidadeParticipantes(
                dto.quantidadeParticipantes()
        );

        return aulaMapper.toResponseDTO(
                aulaRepository.save(aula)
        );
    }

    // =====================================================
    // DELETAR AULA
    // =====================================================

    public void deletarAula(
            Long id,
            Professor professor
    ) {

        aulaRepository.delete(
                buscarEValidarPosse(id, professor)
        );
    }

    // =====================================================
    // VALIDAR CONFLITO DE HORÁRIO
    // =====================================================

    private void validarHorarioSemConflito(
            AulaRequestDTO dto,
            Professor professor,
            Long idIgnorado
    ) {

        if (dto.data() == null || dto.horario() == null) {
            throw new IllegalArgumentException(
                    "A data e o horário da aula são obrigatórios"
            );
        }

        if (dto.duracao() == null || dto.duracao() < 1) {
            throw new IllegalArgumentException(
                    "A duração mínima da aula é de 1 hora"
            );
        }

        LocalTime horarioInicio = dto.horario();
        LocalTime horarioFim = horarioInicio.plusHours(dto.duracao());

        if (!horarioFim.isAfter(horarioInicio)) {
            throw new IllegalArgumentException(
                    "A duração da aula ultrapassa o limite de um dia"
            );
        }

        List<Aula> aulasDoDia =
                aulaRepository.findAllByProfessorAndData(
                        professor,
                        dto.data()
                );

        boolean existeConflito = aulasDoDia.stream()
                .filter(aula -> idIgnorado == null
                        || !aula.getId().equals(idIgnorado))
                .anyMatch(aula -> {

                    LocalTime inicioExistente = aula.getHorario();

                    LocalTime fimExistente =
                            inicioExistente.plusHours(aula.getDuracao());

                    return horarioInicio.isBefore(fimExistente)
                            && inicioExistente.isBefore(horarioFim);
                });

        if (existeConflito) {
            throw new IllegalArgumentException(
                    "O professor já possui uma aula nesse período. "
                            + "Escolha outro horário para esta aula."
            );
        }
    }

    // =====================================================
    // VALIDAR FORMATO E PARTICIPANTES
    // =====================================================

    private void validarFormatoEParticipantes(
            AulaRequestDTO dto
    ) {

        Integer participantes = dto.quantidadeParticipantes();

        if (participantes == null) {
            throw new IllegalArgumentException(
                    "A quantidade de participantes deve ser informada"
            );
        }

        if (dto.formato() == FormatoAula.INDIVIDUAL
                && participantes != 1) {

            throw new IllegalArgumentException(
                    "Aula individual deve ter exatamente 1 participante"
            );
        }

        if (dto.formato() == FormatoAula.GRUPO
                && participantes < 2) {

            throw new IllegalArgumentException(
                    "Aula em grupo deve ter pelo menos 2 participantes"
            );
        }
    }

    // =====================================================
    // VALIDAR VALOR MÍNIMO
    // =====================================================

    private void validarValorMinimo(
            BigDecimal valorAula,
            Professor professor
    ) {

        if (professor.getTitulacao() == null) {
            throw new IllegalArgumentException(
                    "O professor precisa possuir uma titulação cadastrada "
                            + "para validar o valor mínimo da aula"
            );
        }

        TabelaPreco tabelaPreco = tabelaPrecoRepository
                .findByTitulacao(professor.getTitulacao())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Não existe valor mínimo configurado para a titulação "
                                + professor.getTitulacao()
                ));

        if (valorAula.compareTo(
                tabelaPreco.getValorMinimo()) < 0) {

            throw new IllegalArgumentException(
                    "O valor da aula não pode ser inferior ao mínimo de R$ "
                            + tabelaPreco.getValorMinimo()
                            + " para a titulação "
                            + professor.getTitulacao()
            );
        }
    }
    @Transactional
    public DailyJoinResponseDTO gerarLinkEntradaAula(
            Long id,
            Object principal
    ) {

        Aula aula = aulaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Aula não encontrada."
                ));

        if (aula.getModalidade() != Modalidade.ONLINE) {
            throw new IllegalArgumentException(
                    "Esta aula não possui modalidade online."
            );
        }

        boolean ehProfessor = false;
        String nomeParticipante;
        String papel;

        if (principal instanceof Professor professor) {

            if (aula.getProfessor() == null
                    || !aula.getProfessor().getId()
                    .equals(professor.getId())) {

                throw new AccessDeniedException(
                        "Você não tem permissão para entrar como professor nesta aula."
                );
            }

            ehProfessor = true;
            nomeParticipante = professor.getNome();
            papel = "PROFESSOR";

        } else if (principal instanceof Aluno aluno) {

            boolean matriculaAceita = matriculaRepository
                    .findAllByAulaAndStatusOrderByDataSolicitacaoAsc(
                            aula,
                            StatusMatricula.ACEITA
                    )
                    .stream()
                    .anyMatch(matricula ->
                            matricula.getAluno() != null
                                    && matricula.getAluno().getId()
                                    .equals(aluno.getId())
                    );

            if (!matriculaAceita) {
                throw new AccessDeniedException(
                        "Somente alunos com matrícula aceita podem entrar na aula."
                );
            }

            nomeParticipante = aluno.getNome();
            papel = "ALUNO";

        } else {

            throw new AccessDeniedException(
                    "Usuário não autorizado a entrar nesta aula."
            );
        }

        // Cria a sala caso ainda não exista.
        if (aula.getSalaUrl() == null
                || aula.getSalaUrl().isBlank()) {

            if (!ehProfessor) {
                throw new IllegalStateException(
                        "A sala ainda não foi criada pelo professor."
                );
            }

            DailyRoomResponseDTO sala =
                    dailyService.criarSalaComGravacao();

            aula.setSalaUrl(sala.url());
            aula.setSalaNome(sala.name());

            aulaRepository.save(aula);
        }

        String nomeSala = aula.getSalaNome();

        if (nomeSala == null || nomeSala.isBlank()) {
            throw new IllegalStateException(
                    "O nome da sala Daily não está cadastrado."
            );
        }

        // Cada participante recebe seu próprio token.
        String token = dailyService.gerarToken(
                nomeSala,
                nomeParticipante,
                ehProfessor
        );

        String linkIndividual = dailyService.gerarLinkEntrada(
                aula.getSalaUrl(),
                token
        );

        return new DailyJoinResponseDTO(
                linkIndividual,
                nomeSala,
                nomeParticipante,
                papel
        );
    }
    // =====================================================
    // BUSCAR E VALIDAR POSSE DA AULA
    // =====================================================

    private Aula buscarEValidarPosse(
            Long id,
            Professor professor
    ) {

        Aula aula = aulaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Aula não encontrada"
                ));

        if (aula.getProfessor() == null
                || !aula.getProfessor().getId()
                .equals(professor.getId())) {

            throw new AccessDeniedException(
                    "Você não tem permissão para acessar essa aula"
            );
        }

        return aula;
    }

    // =====================================================
    // VALIDAR MATÉRIA DO PROFESSOR
    // =====================================================

    private void validarMateriaDoProfessor(
            Materia materia,
            Professor professor
    ) {

        if (materia.getProfessor() == null
                || !materia.getProfessor().getId()
                .equals(professor.getId())) {

            throw new AccessDeniedException(
                    "Você não tem permissão para utilizar essa matéria"
            );
        }
    }

    // =====================================================
    // HU014 / HU015 - INICIAR AULA ONLINE COM GRAVAÇÃO
    // =====================================================


    public AulaResponseDTO iniciarAula(
            Long id,
            Professor professor
    ) {

        Aula aula = buscarEValidarPosse(id, professor);

        if (aula.getModalidade() != Modalidade.ONLINE) {
            throw new IllegalArgumentException(
                    "Só é possível iniciar sala de vídeo para aulas "
                            + "com modalidade ONLINE"
            );
        }

        boolean salaCriadaAgora = false;

        // Cria a sala privada somente se ela ainda não existir.
        if (aula.getSalaUrl() == null
                || aula.getSalaUrl().isBlank()) {

            DailyRoomResponseDTO sala =
                    dailyService.criarSalaComGravacao();

            if (sala == null
                    || sala.url() == null
                    || sala.url().isBlank()
                    || sala.name() == null
                    || sala.name().isBlank()) {

                throw new IllegalStateException(
                        "A Daily não retornou um link válido para a sala."
                );
            }

            aula.setSalaUrl(sala.url());
            aula.setSalaNome(sala.name());

            aula = aulaRepository.save(aula);

            salaCriadaAgora = true;
        }

        if (aula.getSalaNome() == null
                || aula.getSalaNome().isBlank()) {

            throw new IllegalStateException(
                    "O nome da sala Daily não está cadastrado."
            );
        }

        List<Matricula> matriculasAceitas =
                matriculaRepository
                        .findAllByAulaAndStatusOrderByDataSolicitacaoAsc(
                                aula,
                                StatusMatricula.ACEITA
                        );

        System.out.println(
                "Aula " + aula.getId()
                        + " - matrículas aceitas: "
                        + matriculasAceitas.size()
        );

        /*
         * Cada aluno recebe seu próprio token.
         * Não enviar apenas a URL da sala privada.
         */
        if (salaCriadaAgora) {

            String nomeMateria = aula.getMateria().getNome();

            for (Matricula matricula : matriculasAceitas) {

                Aluno aluno = matricula.getAluno();

                if (aluno == null
                        || aluno.getEmail() == null
                        || aluno.getEmail().isBlank()) {
                    continue;
                }

                try {

                    String tokenAluno = dailyService.gerarToken(
                            aula.getSalaNome(),
                            aluno.getNome(),
                            false
                    );

                    String linkIndividual = dailyService.gerarLinkEntrada(
                            aula.getSalaUrl(),
                            tokenAluno
                    );

                    String assunto =
                            "Link da aula online - " + nomeMateria;

                    String mensagem =
                            "Olá, " + aluno.getNome() + "!\n\n"
                                    + "Sua matrícula foi aceita e a sala "
                                    + "virtual da aula foi criada.\n\n"
                                    + "Matéria: " + nomeMateria + "\n"
                                    + "Data: " + aula.getData() + "\n"
                                    + "Horário: " + aula.getHorario() + "\n\n"
                                    + "Acesse a sala pelo seu link individual:\n\n"
                                    + linkIndividual + "\n\n"
                                    + "Este link contém seu acesso pessoal "
                                    + "à sala virtual.\n\n"
                                    + "Equipe EnAula";

                    emailService.enviarEmail(
                            aluno.getEmail(),
                            assunto,
                            mensagem
                    );

                } catch (Exception e) {

                    System.err.println(
                            "Não foi possível gerar ou enviar o link "
                                    + "para o aluno "
                                    + aluno.getId()
                                    + ": "
                                    + e.getMessage()
                    );
                }
            }
        }

        return aulaMapper.toResponseDTO(aula);
    }


    /**
     * Busca uma gravação concluída na Daily,
     * baixa o arquivo e armazena no MinIO.
     */
    @Transactional
    public AulaResponseDTO sincronizarGravacaoDaily(
            Long id,
            Professor professor
    ) {

        Aula aula = buscarEValidarPosse(id, professor);

        if (aula.getModalidade() != Modalidade.ONLINE) {
            throw new IllegalArgumentException(
                    "Somente aulas online possuem gravação da Daily."
            );
        }

        if (aula.getSalaNome() == null
                || aula.getSalaNome().isBlank()) {

            throw new IllegalStateException(
                    "Esta aula ainda não possui uma sala Daily cadastrada."
            );
        }

        // Procura uma gravação finalizada para a sala.
        String recordingId =
                dailyService.buscarIdUltimaGravacaoConcluida(
                        aula.getSalaNome()
                );

        if (recordingId == null) {
            throw new IllegalStateException(
                    "A gravação ainda não está pronta na Daily. "
                            + "Aguarde alguns minutos e tente novamente."
            );
        }

        // Evita importar novamente a mesma gravação.
        if (recordingId.equals(aula.getGravacaoDailyId())
                && aula.getGravacaoChaveObjeto() != null
                && !aula.getGravacaoChaveObjeto().isBlank()) {

            return aulaMapper.toResponseDTO(aula);
        }

        String linkDownload =
                dailyService.gerarLinkDownloadGravacao(recordingId);

        HttpURLConnection conexao = null;

        String chaveObjeto =
                "aulas/" + id + "/daily-" + recordingId + ".mp4";

        String nomeOriginal =
                "gravacao-aula-" + id + ".mp4";

        String chaveAnterior = aula.getGravacaoChaveObjeto();

        try {

            conexao = (HttpURLConnection)
                    URI.create(linkDownload).toURL().openConnection();

            conexao.setRequestMethod("GET");
            conexao.setConnectTimeout(30000);
            conexao.setReadTimeout(300000);

            int statusHttp = conexao.getResponseCode();

            if (statusHttp < 200 || statusHttp >= 300) {
                throw new IllegalStateException(
                        "A Daily não permitiu baixar o arquivo. HTTP "
                                + statusHttp
                );
            }

            long tamanho = conexao.getContentLengthLong();

            if (tamanho > TAMANHO_MAXIMO_GRAVACAO) {
                throw new IllegalStateException(
                        "A gravação ultrapassa o limite de 500 MB "
                                + "configurado no EnAula."
                );
            }

            String tipoConteudo = conexao.getContentType();

            if (tipoConteudo == null
                    || !tipoConteudo.startsWith("video/")) {
                tipoConteudo = "video/mp4";
            }

            if (tipoConteudo.contains("webm")) {

                nomeOriginal = "gravacao-aula-" + id + ".webm";

                chaveObjeto =
                        "aulas/" + id + "/daily-" + recordingId + ".webm";
            }

            // Transfere diretamente o arquivo para o MinIO.
            try (InputStream video = conexao.getInputStream()) {

                PutObjectArgs.Builder objeto =
                        PutObjectArgs.builder()
                                .bucket(bucketGravacoes)
                                .object(chaveObjeto)
                                .contentType(tipoConteudo);

                if (tamanho >= 0) {
                    objeto.stream(video, tamanho, -1);
                } else {
                    objeto.stream(video, -1, 10 * 1024 * 1024);
                }

                minioClient.putObject(objeto.build());
            }

        } catch (Exception e) {

            throw new RuntimeException(
                    "Não foi possível importar a gravação da Daily para o MinIO.",
                    e
            );

        } finally {

            if (conexao != null) {
                conexao.disconnect();
            }
        }

        // Atualiza os dados da gravação no banco.
        aula.setGravacaoChaveObjeto(chaveObjeto);
        aula.setGravacaoNomeOriginal(nomeOriginal);
        aula.setGravacaoDailyId(recordingId);
        aula.setGravacaoDataEnvio(LocalDateTime.now());

        Aula aulaSalva = aulaRepository.save(aula);

        // Remove a gravação anterior somente depois do novo upload.
        if (chaveAnterior != null
                && !chaveAnterior.equals(chaveObjeto)) {

            removerGravacaoSilenciosamente(chaveAnterior);
        }

        // Envia o e-mail para os alunos com matrícula aceita.
        notificarAlunosSobreGravacao(aulaSalva);

        return aulaMapper.toResponseDTO(aulaSalva);
    }


    // =====================================================
    // ENVIAR GRAVAÇÃO MANUAL PARA O MINIO
    // =====================================================

    @Transactional
    public AulaResponseDTO enviarGravacao(
            Long id,
            Professor professor,
            MultipartFile arquivo
    ) {

        Aula aula = buscarEValidarPosse(id, professor);

        if (arquivo == null || arquivo.isEmpty()) {
            throw new IllegalArgumentException("Arquivo vazio.");
        }

        String tipoConteudo = arquivo.getContentType();

        if (tipoConteudo == null
                || !TIPOS_VIDEO_PERMITIDOS.contains(tipoConteudo)) {

            throw new IllegalArgumentException(
                    "Tipo de vídeo não permitido: " + tipoConteudo
            );
        }

        if (arquivo.getSize() > TAMANHO_MAXIMO_GRAVACAO) {
            throw new IllegalArgumentException(
                    "Vídeo muito grande. Tamanho máximo: 500MB."
            );
        }

        if (aula.getGravacaoChaveObjeto() != null) {
            removerGravacaoSilenciosamente(
                    aula.getGravacaoChaveObjeto()
            );
        }

        String nomeOriginal = arquivo.getOriginalFilename();

        if (nomeOriginal == null || nomeOriginal.isBlank()) {
            nomeOriginal = "gravacao-aula-" + id + ".mp4";
        }

        String chaveObjeto =
                "aulas/" + id + "/"
                        + UUID.randomUUID() + "_"
                        + nomeOriginal;

        try {

            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketGravacoes)
                            .object(chaveObjeto)
                            .stream(
                                    arquivo.getInputStream(),
                                    arquivo.getSize(),
                                    -1
                            )
                            .contentType(tipoConteudo)
                            .build()
            );

        } catch (Exception e) {

            throw new RuntimeException(
                    "Falha ao enviar gravação para o MinIO.",
                    e
            );
        }

        aula.setGravacaoChaveObjeto(chaveObjeto);
        aula.setGravacaoNomeOriginal(nomeOriginal);
        aula.setGravacaoDataEnvio(LocalDateTime.now());

        Aula aulaSalva = aulaRepository.save(aula);

        notificarAlunosSobreGravacao(aulaSalva);

        return aulaMapper.toResponseDTO(aulaSalva);
    }

    // =====================================================
    // NOTIFICAR ALUNOS SOBRE A GRAVAÇÃO
    // =====================================================

    private void notificarAlunosSobreGravacao(Aula aula) {

        try {

            MinioClient clienteLinksPublicos =
                    MinioClient.builder()
                            .endpoint(minioPublicUrl)
                            .credentials(
                                    minioAccessKey,
                                    minioSecretKey
                            )
                            .build();

            String linkDownload =
                    clienteLinksPublicos.getPresignedObjectUrl(
                            GetPresignedObjectUrlArgs.builder()
                                    .method(Method.GET)
                                    .bucket(bucketGravacoes)
                                    .object(aula.getGravacaoChaveObjeto())
                                    .expiry(validadeLinkGravacaoSegundos)
                                    .build()
                    );

            List<Matricula> matriculasAceitas =
                    matriculaRepository
                            .findAllByAulaAndStatusOrderByDataSolicitacaoAsc(
                                    aula,
                                    StatusMatricula.ACEITA
                            );

            String nomeMateria =
                    aula.getMateria() != null
                            ? aula.getMateria().getNome()
                            : "Aula EnAula";

            for (Matricula matricula : matriculasAceitas) {

                Aluno aluno = matricula.getAluno();

                if (aluno == null
                        || aluno.getEmail() == null
                        || aluno.getEmail().isBlank()) {
                    continue;
                }

                String nomeAluno =
                        aluno.getNome() != null
                                ? aluno.getNome()
                                : "aluno(a)";

                emailService.enviarEmailGravacao(
                        aluno.getEmail(),
                        nomeAluno,
                        nomeMateria,
                        aula.getData().toString(),
                        aula.getHorario().toString(),
                        linkDownload,
                        validadeLinkGravacaoSegundos
                );
            }

        } catch (Exception e) {

            System.err.println(
                    "Não foi possível enviar o link da gravação da aula "
                            + aula.getId()
                            + ": " + e.getMessage()
            );
        }
    }

    // =====================================================
    // REMOVER GRAVAÇÃO ANTIGA DO MINIO
    // =====================================================

    private void removerGravacaoSilenciosamente(
            String chaveObjeto
    ) {

        try {

            minioClient.removeObject(
                    RemoveObjectArgs.builder()
                            .bucket(bucketGravacoes)
                            .object(chaveObjeto)
                            .build()
            );

        } catch (Exception e) {

            System.err.println(
                    "Não foi possível remover a gravação antiga: "
                            + e.getMessage()
            );
        }
    }

    // =====================================================
    // HU024 - BAIXAR GRAVAÇÃO
    // =====================================================

    public void baixarGravacao(
            Long id,
            Object principal,
            HttpServletResponse response
    ) {

        Aula aula = aulaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Aula não encontrada"
                ));

        validarAcessoGravacao(aula, principal);

        if (aula.getGravacaoChaveObjeto() == null
                || aula.getGravacaoChaveObjeto().isBlank()) {

            throw new ResourceNotFoundException(
                    "Essa aula ainda não possui gravação disponível."
            );
        }

        validarPrazoRetencaoGravacao(aula);

        String nomeArquivo = aula.getGravacaoNomeOriginal();

        if (nomeArquivo == null || nomeArquivo.isBlank()) {
            nomeArquivo = "gravacao-aula-" + aula.getId() + ".mp4";
        }

        nomeArquivo = nomeArquivo
                .replace("\"", "")
                .replace("\r", "")
                .replace("\n", "");

        try (InputStream stream = minioClient.getObject(
                GetObjectArgs.builder()
                        .bucket(bucketGravacoes)
                        .object(aula.getGravacaoChaveObjeto())
                        .build()
        )) {

            response.setContentType("video/mp4");

            response.setHeader(
                    "Content-Disposition",
                    "attachment; filename=\"" + nomeArquivo + "\""
            );

            stream.transferTo(response.getOutputStream());
            response.flushBuffer();

        } catch (Exception e) {

            throw new RuntimeException(
                    "Falha ao baixar gravação do MinIO.",
                    e
            );
        }
    }

    // =====================================================
    // HU024 - VALIDAR PRAZO DE RETENÇÃO
    // =====================================================

    private void validarPrazoRetencaoGravacao(Aula aula) {

        LocalDateTime inicioRetencao =
                aula.getGravacaoDataEnvio();

        if (inicioRetencao == null) {

            inicioRetencao = LocalDateTime.of(
                    aula.getData(),
                    aula.getHorario()
            ).plusHours(aula.getDuracao());
        }

        LocalDateTime limiteRetencao =
                inicioRetencao.plusDays(diasRetencaoGravacao);

        if (LocalDateTime.now().isAfter(limiteRetencao)) {

            throw new AccessDeniedException(
                    "O prazo de retenção desta gravação expirou."
            );
        }
    }

    // =====================================================
    // HU024 - VALIDAR ACESSO À GRAVAÇÃO
    // =====================================================

    private void validarAcessoGravacao(
            Aula aula,
            Object principal
    ) {

        if (principal instanceof Professor professor) {

            if (aula.getProfessor() != null
                    && aula.getProfessor().getId()
                    .equals(professor.getId())) {
                return;
            }

            throw new AccessDeniedException(
                    "Você não tem permissão para acessar essa gravação."
            );
        }

        if (principal instanceof Aluno aluno) {

            boolean matriculado = matriculaRepository
                    .findAllByAulaAndStatusOrderByDataSolicitacaoAsc(
                            aula,
                            StatusMatricula.ACEITA
                    )
                    .stream()
                    .anyMatch(m ->
                            m.getAluno() != null
                                    && m.getAluno().getId()
                                    .equals(aluno.getId())
                    );

            if (!matriculado) {

                throw new AccessDeniedException(
                        "Você não tem permissão para acessar essa gravação."
                );
            }

            LocalDateTime fimAula = LocalDateTime.of(
                    aula.getData(),
                    aula.getHorario()
            ).plusHours(aula.getDuracao());

            if (LocalDateTime.now().isBefore(fimAula)) {

                throw new AccessDeniedException(
                        "A gravação só poderá ser acessada após "
                                + "o término da aula."
                );
            }

            return;
        }

        throw new AccessDeniedException(
                "Usuário não autorizado."
        );
    }
}
