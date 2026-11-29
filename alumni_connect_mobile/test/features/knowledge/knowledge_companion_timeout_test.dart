import 'package:dio/dio.dart';
import 'package:flutter/services.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http_mock_adapter/http_mock_adapter.dart';

import 'package:alumni_connect_mobile/core/network/api_client.dart';
import 'package:alumni_connect_mobile/core/storage/secure_storage_service.dart';
import 'package:alumni_connect_mobile/features/app_repository.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const storageChannel = MethodChannel(
    'plugins.it_nomads.com/flutter_secure_storage',
  );
  TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
      .setMockMethodCallHandler(storageChannel, (call) async => null);

  test(
    'only Knowledge Companion send uses the extended Dio timeouts',
    () async {
      final requests = <RequestOptions>[];
      final dio = Dio(
        BaseOptions(
          baseUrl: 'https://api.example.test',
          connectTimeout: const Duration(seconds: 15),
          receiveTimeout: const Duration(seconds: 20),
          responseType: ResponseType.plain,
        ),
      );
      dio.interceptors.add(
        InterceptorsWrapper(
          onRequest: (options, handler) {
            requests.add(options);
            handler.next(options);
          },
        ),
      );
      // Route and method matching avoids requiring mocked request headers/body.
      final adapter = DioAdapter(
        dio: dio,
        matcher: const UrlRequestMatcher(matchMethod: true),
      );
      const messagePath = '/api/knowledge/companion/conversations/31/messages';
      adapter.onPost(messagePath, (server) => server.reply(200, []));
      adapter.onGet(
        '/api/knowledge/companion/conversations',
        (server) => server.reply(200, []),
      );

      final repository = AppRepository(
        ApiClient(SecureStorageService(const FlutterSecureStorage()), dio: dio),
      );
      final messages = await repository.askKnowledgeQuestion(
        31,
        'How can I prepare?',
      );
      final conversations = await repository.knowledgeConversations();

      expect(messages, isEmpty);
      expect(conversations, isEmpty);
      expect(requests, hasLength(2));
      expect(requests[0].path, messagePath);
      expect(requests[0].connectTimeout, const Duration(seconds: 90));
      expect(requests[0].receiveTimeout, const Duration(seconds: 120));
      expect(requests[1].path, '/api/knowledge/companion/conversations');
      expect(requests[1].connectTimeout, const Duration(seconds: 15));
      expect(requests[1].receiveTimeout, const Duration(seconds: 20));
    },
  );
}
