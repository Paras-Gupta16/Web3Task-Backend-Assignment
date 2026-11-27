package com.example.Backend_Intern;

import com.example.Backend_Intern.repository.DeliveryRecordRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
class BackendInternApplicationTests {
	@MockitoBean
	DeliveryRecordRepository deliveryRecordRepository;

	@Test
	void contextLoads() {
	}

}
