package com.abhijeet.ai_knowledge_assistant.config;

import com.abhijeet.ai_knowledge_assistant.repository.MemoryRepository;
import com.abhijeet.ai_knowledge_assistant.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DemoDataSeederTest {

    @Test
    void doesNotCreateSharedDemoAccountWhenDisabled() {
        UserRepository users = mock(UserRepository.class);
        MemoryRepository memories = mock(MemoryRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(users.findByUsername("admin")).thenReturn(java.util.Optional.empty());

        new DemoDataSeeder(users, memories, encoder, "", false).run(null);

        verify(users, never()).existsByUsername("demo");
        verify(users, never()).save(org.mockito.ArgumentMatchers.any());
        verify(memories, never()).save(org.mockito.ArgumentMatchers.any());
    }
}
