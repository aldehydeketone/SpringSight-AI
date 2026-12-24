package com.mihir.springsightai.log.service;

import com.mihir.springsightai.log.model.ChainCompletenessStatus;
import com.mihir.springsightai.log.model.ExceptionChain;
import com.mihir.springsightai.log.model.ParsedException;
import com.mihir.springsightai.log.service.ExceptionChainParser.TerminationReason;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExceptionChainParserTest {

    private final ExceptionChainParser parser = new ExceptionChainParser();

    @Test
    void case01_simpleExceptionWithFramesOnlyIsConfirmed() {
        String raw = """
                java.lang.IllegalStateException: Bad state
                \tat com.example.OrderService.process(OrderService.java:42)
                \tat com.example.OrderController.create(OrderController.java:19)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.getTopException().getExceptionType()).isEqualTo("java.lang.IllegalStateException");
        assertThat(chain.getTopException().getCausedBy()).isNull();
        assertThat(chain.getTopException().getFrames()).hasSize(2);
        assertThat(chain.getTopException().getFrames().get(0).getFileName()).isEqualTo("OrderService.java");
        assertThat(chain.getTopException().getFrames().get(0).getLineNumber()).isEqualTo(42);
        assertThat(chain.rootException()).isSameAs(chain.getTopException());
    }

    @Test
    void case02_threeLevelNestedCausedByAtIdenticalIndentBuildsLinearChain() {
        String raw = """
                com.example.AppException: top failure
                \tat com.example.A.run(A.java:10)
                Caused by: com.example.MidException: mid failure
                \tat com.example.B.run(B.java:20)
                Caused by: java.sql.SQLException: connection refused
                \tat com.example.DatabaseService.connect(DatabaseService.java:18)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        ParsedException a = chain.getTopException();
        ParsedException b = a.getCausedBy();
        ParsedException c = b.getCausedBy();

        assertThat(a.getExceptionType()).isEqualTo("com.example.AppException");
        assertThat(b.getExceptionType()).isEqualTo("com.example.MidException");
        assertThat(c.getExceptionType()).isEqualTo("java.sql.SQLException");
        assertThat(c.getCausedBy()).isNull();
        assertThat(a.isMalformed()).isFalse();
        assertThat(b.isMalformed()).isFalse();
        assertThat(c.isMalformed()).isFalse();
        assertThat(chain.rootException()).isSameAs(c);
    }

    @Test
    void case03_multipleSuppressedExceptionsAreSiblingsUnderParent() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                \tSuppressed: java.io.IOException: close stream 1
                \t\tat com.example.Stream1.close(Stream1.java:11)
                \tSuppressed: java.io.IOException: close stream 2
                \t\tat com.example.Stream2.close(Stream2.java:22)
                \tSuppressed: java.io.IOException: close stream 3
                \t\tat com.example.Stream3.close(Stream3.java:33)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.getTopException().getSuppressed()).hasSize(3);
        assertThat(chain.getTopException().getSuppressed())
                .extracting(ParsedException::getMessage)
                .containsExactly("close stream 1", "close stream 2", "close stream 3");
        assertThat(chain.getTopException().getSuppressed().get(0).getSuppressed()).isEmpty();
    }

    @Test
    void case04_causeInsideSuppressedAttachesToSuppressedNode() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                \tSuppressed: java.io.IOException: close failed
                \t\tat com.example.Resource.close(Resource.java:15)
                \tCaused by: java.net.SocketException: broken pipe
                \t\tat com.example.Socket.flush(Socket.java:88)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        ParsedException suppressed = chain.getTopException().getSuppressed().get(0);
        assertThat(suppressed.getCausedBy()).isNotNull();
        assertThat(suppressed.getCausedBy().getExceptionType()).isEqualTo("java.net.SocketException");
        assertThat(chain.getTopException().getCausedBy()).isNull();
    }

    @Test
    void case05_suppressedInsideCauseAttachesToCauseNode() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                Caused by: java.sql.SQLException: db error
                \tat com.example.Repo.save(Repo.java:50)
                \tSuppressed: java.sql.SQLException: rollback failed
                \t\tat com.example.Tx.rollback(Tx.java:25)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.getTopException().getSuppressed()).isEmpty();
        ParsedException cause = chain.getTopException().getCausedBy();
        assertThat(cause.getSuppressed()).hasSize(1);
        assertThat(cause.getSuppressed().get(0).getMessage()).isEqualTo("rollback failed");
    }

    @Test
    void case06_deepNestingThenReturnToShallowerAncestor() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                \tSuppressed: java.io.IOException: sup1
                \t\tat com.example.Sup1.close(Sup1.java:1)
                \tCaused by: java.lang.IllegalStateException: sup1-cause
                \t\tat com.example.Sup1Cause.check(Sup1Cause.java:2)
                Caused by: java.sql.SQLException: outer-cause
                \tat com.example.Db.query(Db.java:3)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.getTopException().getCausedBy()).isNotNull();
        assertThat(chain.getTopException().getCausedBy().getExceptionType()).isEqualTo("java.sql.SQLException");
        assertThat(chain.getTopException().getSuppressed().get(0).getCausedBy().getExceptionType())
                .isEqualTo("java.lang.IllegalStateException");
    }

    @Test
    void case07_truncationIndicatorDoesNotDowngradeStatus() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                Caused by: java.sql.SQLException: root
                \tat com.example.Db.query(Db.java:3)
                \t... 14 more""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.getTopException().getCausedBy().getTruncatedFrameCount()).isEqualTo(14);
    }

    @Test
    void case08_malformedCausedByIndentationCreatesOrphanAndForcesPartial() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                   Caused by: java.sql.SQLException: weird indent
                \tat com.example.Db.query(Db.java:3)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.PARTIAL);
        assertThat(chain.getTopException().getCausedBy()).isNotNull();
        assertThat(chain.getTopException().getCausedBy().isMalformed()).isTrue();
    }

    @Test
    void case09_malformedSuppressedIndentationCreatesOrphanAndForcesPartial() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                    Suppressed: java.io.IOException: weird indent
                \tat com.example.Stream.close(Stream.java:3)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.PARTIAL);
        assertThat(chain.getTopException().getSuppressed()).hasSize(1);
        assertThat(chain.getTopException().getSuppressed().get(0).isMalformed()).isTrue();
    }

    @Test
    void case10_eofTerminationIsAlwaysPartialEvenWhenClean() {
        String raw = """
                java.lang.IllegalStateException: clean trace
                \tat com.example.Service.run(Service.java:10)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.EOF);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.PARTIAL);
    }

    @Test
    void case11_unrecognizedLineMarksCurrentNodeMalformedAndPreservesRawStackTrace() {
        String raw = """
                java.lang.IllegalStateException: outer
                \tat com.example.Service.run(Service.java:10)
                some unexpected diagnostic line here""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.PARTIAL);
        assertThat(chain.getTopException().isMalformed()).isTrue();
        assertThat(chain.getRawStackTrace()).contains("some unexpected diagnostic line here");
    }

    @Test
    void case12_sqlAndHibernateLinesGoToAdditionalContextWithoutMalformedFlag() {
        String raw = """
                org.hibernate.exception.ConstraintViolationException: could not execute statement
                SQL Error: 1062
                SQLState: 23000
                Hibernate: insert into users (email) values (?)
                \tat org.hibernate.internal.SessionImpl.save(SessionImpl.java:123)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.getTopException().isMalformed()).isFalse();
        assertThat(chain.getTopException().getAdditionalContext()).containsExactly(
                "SQL Error: 1062",
                "SQLState: 23000",
                "Hibernate: insert into users (email) values (?)"
        );
    }

    @Test
    void case13_bareExceptionHeaderOnSecondLineReplacesGenericLogMessage() {
        String raw = """
                2026-06-18 10:15:25.992 ERROR 12456 --- [main] o.s.b.SpringApplication : Application run failed
                org.springframework.beans.factory.BeanCreationException: Error creating bean
                \tat com.example.UserService.loadUser(UserService.java:42)""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.CONFIRMED);
        assertThat(chain.getTopException().getExceptionType())
                .isEqualTo("org.springframework.beans.factory.BeanCreationException");
        assertThat(chain.getTopException().getMessage()).isEqualTo("Error creating bean");
        assertThat(chain.getTopException().getFrames()).hasSize(1);
    }

    @Test
    void case14_maxDepthAndMaxFramesStopGracefullyAndMarkMalformed() {
        StringBuilder deep = new StringBuilder("java.lang.RuntimeException: top\n");
        for (int i = 0; i < ExceptionChainParser.MAX_CHAIN_DEPTH + 15; i++) {
            deep.append("Caused by: java.lang.RuntimeException: level-").append(i).append("\n");
            deep.append("\tat com.example.Depth.m(Depth.java:").append(i).append(")\n");
        }
        ExceptionChain deepChain = parser.parse(deep.toString(), TerminationReason.NEW_ENTRY_BOUNDARY);
        assertThat(deepChain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.PARTIAL);

        StringBuilder manyFrames = new StringBuilder("java.lang.RuntimeException: top\n");
        for (int i = 0; i < ExceptionChainParser.MAX_FRAMES_PER_EXCEPTION + 10; i++) {
            manyFrames.append("\tat com.example.Loop.step(Loop.java:").append(i).append(")\n");
        }
        ExceptionChain wideChain = parser.parse(manyFrames.toString(), TerminationReason.NEW_ENTRY_BOUNDARY);
        assertThat(wideChain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.PARTIAL);
        assertThat(wideChain.getTopException().isMalformed()).isTrue();
        assertThat(wideChain.getTopException().getFrames()).hasSize(ExceptionChainParser.MAX_FRAMES_PER_EXCEPTION);
    }

    @Test
    void danglingCausedByWithNoFramesIsPartial() {
        String raw = """
                java.lang.RuntimeException: outer
                \tat com.example.Main.run(Main.java:10)
                Caused by: java.sql.SQLException: no frames emitted""";

        ExceptionChain chain = parser.parse(raw, TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.PARTIAL);
    }

    @Test
    void unparseableGenericHeaderOnlyReturnsUnknown() {
        ExceptionChain chain = parser.parse("Some completely generic message", TerminationReason.NEW_ENTRY_BOUNDARY);

        assertThat(chain.getChainCompletenessStatus()).isEqualTo(ChainCompletenessStatus.UNKNOWN);
    }
}
