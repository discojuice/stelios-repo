package com.example.demo.service;

import com.example.demo.entity.BlogPost;
import com.example.demo.repository.BlogPostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class BlogPostServiceTest {
    @Test
    void returnsEmptyWithoutFetchingPostsWhenThereAreNoGroups() {
        BlogPostRepository repository = mock(BlogPostRepository.class);
        when(repository.findDistinctGroupIds(PageRequest.of(0, 5))).thenReturn(List.of());
        assertEquals(List.of(), new BlogPostService(repository).getPostsPage(0, 5));
        verify(repository, never()).findByGroupIdInOrderByCreatedOnDesc(anyList());
    }

    @Test
    void fetchesPostsFromAllGroupsOnRequestedPage() {
        BlogPostRepository repository = mock(BlogPostRepository.class);
        List<Integer> groups = List.of(1, 2);
        List<BlogPost> posts = List.of(new BlogPost());
        when(repository.findDistinctGroupIds(PageRequest.of(2, 3))).thenReturn(groups);
        when(repository.findByGroupIdInOrderByCreatedOnDesc(groups)).thenReturn(posts);
        assertEquals(posts, new BlogPostService(repository).getPostsPage(2, 3));
        verify(repository).findByGroupIdInOrderByCreatedOnDesc(groups);
    }
}
