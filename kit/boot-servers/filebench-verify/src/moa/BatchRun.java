package moa;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.configuration.support.DefaultBatchConfiguration;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.Map;

/** Spring Batch 예제 실행: 스프링 부트가 만들어 주는 빈(JobRepository · DataSource · TransactionManager)을 대신 만들고 예제의 @Configuration · @Component 를 올린다. */
public final class BatchRun {

    @Configuration
    static class Infra extends DefaultBatchConfiguration {
        @Bean
        DataSource dataSource() {
            return Support.dataSource();
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }
    }

    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();

    public static BatchRun start(Class<?> owner) {
        new ResourceDatabasePopulator(new ClassPathResource("org/springframework/batch/core/schema-h2.sql")).execute(Support.dataSource());
        BatchRun run = new BatchRun();
        run.context.setClassLoader(owner.getClassLoader());
        run.context.register(Infra.class);
        for (Class<?> type : owner.getDeclaredClasses()) {
            if (type.isAnnotationPresent(Configuration.class) || type.isAnnotationPresent(Component.class)) {
                run.context.register(type);
            }
        }
        run.context.refresh();
        return run;
    }

    public ApplicationContext context() {
        return context;
    }

    public JobLauncher jobLauncher() {
        return context.getBean(JobLauncher.class);
    }

    /** Job 빈이 하나면 그것, 여럿이면 null(예제가 context 에서 이름으로 꺼낸다). */
    public Job job() {
        Map<String, Job> jobs = context.getBeansOfType(Job.class);
        return jobs.size() == 1 ? jobs.values().iterator().next() : null;
    }
}
