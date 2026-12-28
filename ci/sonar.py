"""Check the exact Sonar analysis just submitted, including the zero-issue condition."""
import json
import os
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.parse import urlencode


def read(endpoint, **params):
    url = 'https://sonarcloud.io/api/' + endpoint + '?' + urlencode(params)
    request = Request(url, headers={'Authorization': 'Bearer ' + os.environ['SONAR_TOKEN']})
    with urlopen(request, timeout=30) as response:
        return json.load(response)


task = dict(s.split('=', 1) for s in Path('.scannerwork/report-task.txt').read_text().splitlines() if '=' in s)
analysis = read('ce/task', id=task['ceTaskId'])['task']['analysisId']
status = read('qualitygates/project_status', analysisId=analysis)['projectStatus']
if status['status'] != 'OK':
    raise SystemExit('Sonar quality gate failed')
conditions = {item['metricKey']: item for item in status['conditions']}
condition = conditions.get('new_violations', {})
if condition.get('status') != 'OK' or condition.get('actualValue') != '0':
    raise SystemExit('Missing or nonzero new issues. Require Number of issues on new code = 0.')
print('Sonar gate passed with zero new issues')
